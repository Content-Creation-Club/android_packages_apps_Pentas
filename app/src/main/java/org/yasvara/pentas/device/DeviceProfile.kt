/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.device

import java.io.File

data class ThermalZoneSpec(
    val type: String,
    val tempPath: String,
)

data class CpuClusterSpec(
    val policyDir: String,
    val cpuIds: List<Int>,
    val name: String,
    val hwMaxKhz: Long,
)

data class GpuSpec(
    val curFreqPaths: List<String>,
    val busyPercentPath: String?,
    val availableFreqsPath: String?,
    val devfreqMaxPath: String?,
)

data class DeviceProfile(
    val thermalZones: List<ThermalZoneSpec>,
    val cpuClusters: List<CpuClusterSpec>,
    val gpu: GpuSpec?,
    val batteryTempPath: String?,
    val batteryCurrentNowPath: String?,
    val batteryVoltageNowPath: String?,
    val batteryCapacityPath: String?,
    val batteryStatusPath: String?,
) {
    val cpuTempPaths: List<String> = thermalZones
        .filter {
            val t = it.type.lowercase()
            t.contains("cpu") || t.contains("core") || t.contains("cluster") ||
                t.contains("big") || t.contains("little") || t.contains("prime")
        }
        .map { it.tempPath }

    val gpuTempPaths: List<String> = thermalZones
        .filter {
            val t = it.type.lowercase()
            t.contains("gpu") || t.contains("kgsl") || t.contains("adreno") || t.contains("mali")
        }
        .map { it.tempPath }

    val ddrTempPath: String? = thermalZones
        .firstOrNull {
            val t = it.type.lowercase()
            t.contains("ddr") || t.contains("dram") || t.contains("mem")
        }
        ?.tempPath
}

object DeviceProfiles {
    fun detect(): DeviceProfile {
        val thermalZones = scanThermalZones()
        val cpuClusters = scanCpuClusters()
        val gpu = scanGpu()
        val battery = scanBattery(thermalZones)

        return DeviceProfile(
            thermalZones = thermalZones,
            cpuClusters = cpuClusters,
            gpu = gpu,
            batteryTempPath = battery.tempPath,
            batteryCurrentNowPath = battery.currentNowPath,
            batteryVoltageNowPath = battery.voltageNowPath,
            batteryCapacityPath = battery.capacityPath,
            batteryStatusPath = battery.statusPath,
        )
    }

    private fun scanThermalZones(): List<ThermalZoneSpec> =
        File("/sys/class/thermal").listFiles().orEmpty()
            .filter { it.name.startsWith("thermal_zone") }
            .mapNotNull { zone ->
                val type = runCatching { File(zone, "type").readText().trim() }.getOrNull()
                    ?: return@mapNotNull null
                val temp = File(zone, "temp")
                if (temp.exists()) ThermalZoneSpec(type, temp.absolutePath) else null
            }

    private fun scanCpuClusters(): List<CpuClusterSpec> =
        File("/sys/devices/system/cpu/cpufreq").listFiles().orEmpty()
            .filter { it.isDirectory && it.name.startsWith("policy") }
            .sortedBy { it.name.removePrefix("policy").toIntOrNull() }
            .mapNotNull { policy ->
                fun read(name: String) = runCatching { File(policy, name).readText().trim() }.getOrNull()
                val ids = (read("related_cpus") ?: read("affected_cpus"))
                    ?.split(' ')?.mapNotNull { it.toIntOrNull() }.orEmpty()
                if (ids.isEmpty()) return@mapNotNull null
                CpuClusterSpec(
                    policyDir = policy.absolutePath,
                    cpuIds = ids,
                    name = if (ids.size == 1) "CPU ${ids.first()}" else "CPU ${ids.first()}–${ids.last()}",
                    hwMaxKhz = read("cpuinfo_max_freq")?.toLongOrNull() ?: 0L,
                )
            }

    private fun scanGpu(): GpuSpec? {
        val kgsl = File("/sys/class/kgsl/kgsl-3d0")
        if (kgsl.exists()) {
            return GpuSpec(
                curFreqPaths = listOf(
                    "${kgsl.absolutePath}/gpuclk",
                    "${kgsl.absolutePath}/devfreq/cur_freq",
                ),
                busyPercentPath = "${kgsl.absolutePath}/gpu_busy_percentage",
                availableFreqsPath = "${kgsl.absolutePath}/gpu_available_frequencies",
                devfreqMaxPath = "${kgsl.absolutePath}/devfreq/max_freq",
            )
        }

        // Generic devfreq fallback
        runCatching {
            val devfreq = File("/sys/class/devfreq")
            val gpuDir = devfreq.listFiles()?.firstOrNull {
                it.name.contains("gpu", true) ||
                    it.name.contains("kgsl", true) ||
                    it.name.contains("mali", true) ||
                    it.name.contains("3d0", true)
            }
            if (gpuDir != null && File(gpuDir, "cur_freq").exists()) {
                return GpuSpec(
                    curFreqPaths = listOf("${gpuDir.absolutePath}/cur_freq"),
                    busyPercentPath = File(gpuDir, "load").takeIf { it.exists() }?.absolutePath,
                    availableFreqsPath = File(gpuDir, "available_frequencies")
                        .takeIf { it.exists() }?.absolutePath,
                    devfreqMaxPath = File(gpuDir, "max_freq").takeIf { it.exists() }?.absolutePath,
                )
            }
        }

        return null
    }

    private fun scanBattery(thermalZones: List<ThermalZoneSpec>): BatterySpec {
        // The fuel gauge reads the cell; the batt_therm zone tracks the board. The zone is a fallback only.
        val zoneFallbackPath =
            thermalZones.firstOrNull { it.type.equals("battery", ignoreCase = true) }?.tempPath
                ?: thermalZones.firstOrNull { it.type.equals("batt_therm", ignoreCase = true) }?.tempPath

        val battery = File("/sys/class/power_supply/battery")
        if (battery.exists()) {
            return BatterySpec(
                File(battery, "temp").takeIf { it.exists() }?.absolutePath ?: zoneFallbackPath,
                File(battery, "current_now").takeIf { it.exists() }?.absolutePath,
                File(battery, "voltage_now").takeIf { it.exists() }?.absolutePath,
                File(battery, "capacity").takeIf { it.exists() }?.absolutePath,
                File(battery, "status").takeIf { it.exists() }?.absolutePath,
            )
        }

        runCatching {
            val base = File("/sys/class/power_supply")
            val candidate = base.listFiles()?.firstOrNull { dir ->
                val type = File(dir, "type").takeIf { it.exists() }?.readText()?.trim()
                type.equals("Battery", ignoreCase = true)
            }
            if (candidate != null) {
                return BatterySpec(
                    File(candidate, "temp").takeIf { it.exists() }?.absolutePath ?: zoneFallbackPath,
                    File(candidate, "current_now").takeIf { it.exists() }?.absolutePath,
                    File(candidate, "voltage_now").takeIf { it.exists() }?.absolutePath,
                    File(candidate, "capacity").takeIf { it.exists() }?.absolutePath,
                    File(candidate, "status").takeIf { it.exists() }?.absolutePath,
                )
            }
        }

        return BatterySpec(zoneFallbackPath, null, null, null, null)
    }

    private data class BatterySpec(
        val tempPath: String?,
        val currentNowPath: String?,
        val voltageNowPath: String?,
        val capacityPath: String?,
        val statusPath: String?,
    )
}
