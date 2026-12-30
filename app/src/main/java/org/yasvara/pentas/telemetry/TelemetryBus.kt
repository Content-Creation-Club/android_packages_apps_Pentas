/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.telemetry

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.yasvara.pentas.device.DeviceProfile
import org.yasvara.pentas.device.DeviceProfiles
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/** One cluster's live DVFS state. `scalingMax < hwMax` ⇒ a thermal ceiling is in force. */
data class ClusterSnap(
    val name: String,
    val cpuIds: List<Int>,
    val curKhz: Long,        // avg scaling_cur_freq of the cluster
    val scalingMaxKhz: Long, // current ceiling (thermal .ko / governor)
    val hwMaxKhz: Long,      // silicon max (cpuinfo_max_freq)
)

/** Immutable, whole-device telemetry frame. Everything the UI shows lives here. */
data class TelemetrySnapshot(
    val cpuUsageTotal: Int = 0,
    val cpuUsagePerCluster: List<Float> = emptyList(),
    val cpuCoreUsage: List<Float> = emptyList(),     // per logical core, 0..100
    val cpuFreqPerClusterMhz: List<Int> = emptyList(),
    val cpuFreqMaxKhz: Long = 0,                     // busiest core (panel "x.x GHz" cell)
    val cpuTempC: Float = 0f,                        // max over cpu-typed zones
    val gpuUsage: Int = 0,
    val gpuFreqMhz: Int = 0,
    val gpuCapHz: Long = 0,                          // live devfreq ceiling, 0 if unreadable
    val gpuTempC: Float = 0f,                        // max over gpu-typed zones
    val gpuMemMb: Int = 0,                           // live KGSL/GPU memory allocation (MB)
    val thermalHeadroomReduced: Boolean = false,     // chip-fact: any ceiling pulled
    val ddrTempC: Float = 0f,
    val batteryTempC: Float = 0f,
    val batteryPowerW: Float = 0f,
    val batteryCapacity: Int = 0,
    val batteryCharging: Boolean = false,
    val ramTotalGb: Float = 0f,
    val ramUsedGb: Float = 0f,
    val swapTotalGb: Float = 0f,
    val swapUsedGb: Float = 0f,
    val gpuUsageHistory: List<Int> = emptyList(),
    val cpuClusters: List<ClusterSnap> = emptyList(),
    val tickMs: Long = 0,
)

@Singleton
class TelemetryBus @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _snapshot = MutableStateFlow(TelemetrySnapshot())
    val snapshot: StateFlow<TelemetrySnapshot> = _snapshot.asStateFlow()

    private var refs = 0
    private var job: Job? = null

    private val profile: DeviceProfile by lazy { DeviceProfiles.detect() }
    private val am by lazy { context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager }
    private val battery by lazy { context.getSystemService(BatteryManager::class.java) }
    private val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    private var previousStat: ParsedStat? = null
    private val gpuHist = ArrayDeque<Int>(GPU_HIST)
    private val gpuMemPath by lazy {
        GPU_MEM_CANDIDATES.firstOrNull { (KernelNodeIO.readLong(it) ?: -1L) >= 0 }
    }

    // The sidebar, widgets and stats recorder share a single sampling job.
    @Synchronized
    fun start() {
        if (refs++ != 0) return
        job = scope.launch {
            previousStat = null
            _snapshot.value = buildSnapshot()
            delay(WARMUP_MS)
            while (isActive) {
                _snapshot.value = buildSnapshot()
                delay(TICK_MS)
            }
        }
    }

    @Synchronized
    fun stop() {
        if (--refs == 0) {
            job?.cancel()
            job = null
        }
    }

    private fun buildSnapshot(): TelemetrySnapshot {
        val now = android.os.SystemClock.elapsedRealtime()
        val cpu = computeCpu()

        val clusterUsage = mutableListOf<Float>()
        val clusterFreqMhz = mutableListOf<Int>()
        val clusterSnaps = mutableListOf<ClusterSnap>()
        var cpuCeiling = false
        for (c in profile.cpuClusters) {
            val usages = c.cpuIds.map { cpu.perCore.getOrNull(it) ?: 0f }
            clusterUsage += if (usages.isNotEmpty()) usages.average().toFloat() else 0f
            val curKhz = c.cpuIds.map {
                cpu.perCoreFreqKhz.getOrNull(it) ?: readKhz(coreCurPath(it))
            }.filter { it > 0 }
            val avgCur = if (curKhz.isNotEmpty()) curKhz.average().toLong() else 0L
            val scalingMax = KernelNodeIO.readLong("${c.policyDir}/scaling_max_freq") ?: c.hwMaxKhz
            if (scalingMax in 1 until c.hwMaxKhz - 1_000L) cpuCeiling = true
            clusterFreqMhz += (avgCur / 1000L).toInt()
            clusterSnaps += ClusterSnap(c.name, c.cpuIds, avgCur, scalingMax, c.hwMaxKhz)
        }

        val cpuTemp = maxTemp(profile.cpuTempPaths)
        val gpuTemp = maxTemp(profile.gpuTempPaths)
        val ddrTemp = profile.ddrTempPath?.let { readTempC(it) } ?: 0f

        val gpu = profile.gpu
        val gpuUsage = readGpuBusy(gpu?.busyPercentPath)
        val gpuFreqMhz = readGpuFreqMhz(gpu)
        val gpuScalingMax = gpu?.devfreqMaxPath?.let { KernelNodeIO.readLong(it) } ?: 0L
        val gpuHwMax = gpuHwMaxHz(gpu)
        val gpuCeiling = gpuScalingMax in 1 until gpuHwMax - 1_000_000L

        // BatteryService already supplies the fuel gauge readings; no power_supply access.
        val status = context.registerReceiver(null, batteryFilter)
        val batTemp = (status?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val cap = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        val charging = status?.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING
        val voltageMv = status?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val currentUa = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val powerW = if (currentUa == Int.MIN_VALUE) 0f
            else normalizePowerW(abs(currentUa.toFloat()) * voltageMv / 1_000_000_000f)

        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val totalGb = mem.totalMem / GIB
        val usedGb = (mem.totalMem - mem.availMem) / GIB
        val mi = meminfoMap()
        val swapTotal = mi["SwapTotal"]?.kbToGb() ?: 0f
        val swapUsed = ((mi["SwapTotal"] ?: 0L) - (mi["SwapFree"] ?: 0L)).coerceAtLeast(0).kbToGb()

        gpuHist.addLast(gpuUsage)
        while (gpuHist.size > GPU_HIST) gpuHist.removeFirst()

        return TelemetrySnapshot(
            cpuUsageTotal = cpu.total,
            cpuUsagePerCluster = clusterUsage,
            cpuCoreUsage = cpu.perCore.toList(),
            cpuFreqPerClusterMhz = clusterFreqMhz,
            cpuFreqMaxKhz = cpu.maxFreqKhz,
            cpuTempC = cpuTemp,
            gpuUsage = gpuUsage, gpuFreqMhz = gpuFreqMhz, gpuCapHz = gpuScalingMax,
            gpuTempC = gpuTemp, gpuMemMb = readGpuMemMb(),
            thermalHeadroomReduced = cpuCeiling || gpuCeiling,
            ddrTempC = ddrTemp,
            batteryTempC = batTemp, batteryPowerW = powerW,
            batteryCapacity = cap,
            batteryCharging = charging,
            ramTotalGb = totalGb, ramUsedGb = usedGb,
            swapTotalGb = swapTotal, swapUsedGb = swapUsed,
            gpuUsageHistory = gpuHist.toList(),
            cpuClusters = clusterSnaps,
            tickMs = now,
        )
    }

    private data class CpuStat(
        val total: Int, val perCore: FloatArray,
        val perCoreFreqKhz: LongArray, val maxFreqKhz: Long,
    )

    private fun computeCpu(): CpuStat {
        val p = parseStat()
        val nCores = p?.coreTotal?.size ?: 0
        val perCore = FloatArray(nCores)
        val prev = previousStat
        previousStat = p
        var total = 0
        if (prev != null && p != null) {
            val dT = p.aggTotal - prev.aggTotal
            val dI = p.aggIdle - prev.aggIdle
            if (dT > 0) total = ((dT - dI) * 100 / dT).toInt().coerceIn(0, 100)
            for (i in 0 until nCores) {
                val dt = p.coreTotal[i] - prev.coreTotal.getOrElse(i) { p.coreTotal[i] }
                val di = p.coreIdle[i] - prev.coreIdle.getOrElse(i) { p.coreIdle[i] }
                perCore[i] = if (dt > 0) ((dt - di) * 100f / dt).coerceIn(0f, 100f) else 0f
            }
        }
        val freqs = LongArray(nCores) { readKhz(coreCurPath(it)) }
        return CpuStat(total, perCore, freqs, freqs.maxOrNull() ?: 0L)
    }

    private data class ParsedStat(
        val aggTotal: Long, val aggIdle: Long,
        val coreTotal: LongArray, val coreIdle: LongArray,
    )

    private fun parseStat(): ParsedStat? {
        val text = KernelNodeIO.read("/proc/stat") ?: return null
        var aggT = 0L; var aggI = 0L; var haveAgg = false
        val cT = LongArray(MAX_CORES); val cI = LongArray(MAX_CORES); var top = -1
        for (line in text.lineSequence()) {
            if (!line.startsWith("cpu")) continue
            val parts = line.split(WHITESPACE)
            if (parts.size < 8) continue
            val v0 = parts[1].toLongOrNull() ?: 0L
            val v1 = parts[2].toLongOrNull() ?: 0L
            val v2 = parts[3].toLongOrNull() ?: 0L
            val v3 = parts[4].toLongOrNull() ?: 0L
            val v4 = parts[5].toLongOrNull() ?: 0L
            val v5 = parts[6].toLongOrNull() ?: 0L
            val v6 = parts[7].toLongOrNull() ?: 0L
            val total = v0 + v1 + v2 + v3 + v4 + v5 + v6 + (parts.getOrNull(8)?.toLongOrNull() ?: 0L)
            val idle = v3 + v4
            if (parts[0] == "cpu") { aggT = total; aggI = idle; haveAgg = true }
            else {
                val idx = parts[0].removePrefix("cpu").toIntOrNull() ?: continue
                if (idx in 0 until MAX_CORES) { cT[idx] = total; cI[idx] = idle; if (idx > top) top = idx }
            }
        }
        if (!haveAgg) return null
        val n = (top + 1).coerceAtLeast(0)
        return ParsedStat(aggT, aggI, cT.copyOf(n), cI.copyOf(n))
    }

    private fun readKhz(path: String): Long = KernelNodeIO.readLong(path) ?: 0L
    private fun readTempC(path: String): Float {
        val raw = KernelNodeIO.readLong(path) ?: return 0f
        return if (raw > 1000L) raw / 1000f else raw / 10f
    }
    private fun maxTemp(paths: List<String>): Float {
        var m = 0f
        for (p in paths) { val t = readTempC(p); if (t > m) m = t }
        return m
    }
    private fun readGpuBusy(path: String?): Int {
        if (path == null) return 0
        val t = KernelNodeIO.read(path)?.trim() ?: return 0
        if (t.contains('%')) return t.substringBefore('%').trim().toIntOrNull()?.coerceIn(0, 100) ?: 0
        val ps = t.split(WHITESPACE).filter { it.isNotEmpty() }
        return if (ps.size >= 2) {
            val b = ps[0].toLongOrNull() ?: 0L
            val tot = ps[1].toLongOrNull() ?: 1L
            ((b * 100) / tot.coerceAtLeast(1)).toInt().coerceIn(0, 100)
        } else ps.firstOrNull()?.toIntOrNull()?.coerceIn(0, 100) ?: 0
    }
    private fun readGpuFreqMhz(gpu: org.yasvara.pentas.device.GpuSpec?): Int {
        if (gpu == null) return 0
        for (p in gpu.curFreqPaths) {
            val raw = KernelNodeIO.readLong(p) ?: continue
            if (raw <= 0) continue
            return when {
                raw > 1_000_000L -> (raw / 1_000_000L).toInt()
                raw > 1_000L -> (raw / 1_000L).toInt()
                else -> raw.toInt()
            }
        }
        return 0
    }
    private var gpuHwMaxCache = -1L
    private fun gpuHwMaxHz(gpu: org.yasvara.pentas.device.GpuSpec?): Long {
        if (gpu == null) return 0L
        if (gpuHwMaxCache > 0) return gpuHwMaxCache
        val list = gpu.availableFreqsPath?.let { KernelNodeIO.readLongList(it) }.orEmpty()
        gpuHwMaxCache = list.maxOrNull() ?: 0L
        return gpuHwMaxCache
    }
    private fun meminfoMap(): Map<String, Long> = runCatching {
        (KernelNodeIO.read("/proc/meminfo") ?: "").lineSequence().mapNotNull { l ->
            val c = l.indexOf(':'); if (c < 0) null else
                l.substring(0, c) to (l.substring(c + 1).trim().removeSuffix(" kB").toLongOrNull() ?: 0L)
        }.toMap()
    }.getOrDefault(emptyMap())
    private fun Long.kbToGb(): Float = this / 1_048_576f

    private fun coreCurPath(i: Int) = "/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq"

    /** Normalizes sub-0.05 W noise and IEEE-754 `-0.0f` to positive `0f` so `-0.0 W` never renders. */
    private fun normalizePowerW(w: Float): Float =
        if (!w.isFinite() || abs(w) < POWER_ZERO_EPSILON_W) 0f else w

    private fun readGpuMemMb(): Int {
        val bytes = gpuMemPath?.let { KernelNodeIO.readLong(it) } ?: return 0
        return ((bytes + 524_288L) / 1_048_576L).toInt().coerceAtLeast(0)
    }

    companion object {
        private const val TICK_MS = 1000L
        private const val WARMUP_MS = 180L
        private const val MAX_CORES = 16
        private const val GPU_HIST = 30
        private const val POWER_ZERO_EPSILON_W = 0.05f
        private const val GIB = 1_073_741_824f
        private val WHITESPACE = Regex("\\s+")
        private val GPU_MEM_CANDIDATES = arrayOf(
            "/sys/class/kgsl/kgsl/page_alloc",
            "/sys/class/kgsl/kgsl/mapped",
            "/sys/class/kgsl/kgsl-3d0/gpu_mem",
            "/sys/class/kgsl/kgsl-3d0/page_alloc",
        )
    }
}
