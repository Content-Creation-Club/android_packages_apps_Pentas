/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.session

import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.Process
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.snapshotFlow
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import me.sandai.charging.control.GameChargingSession
import org.yasvara.pentas.Pentas
import org.yasvara.pentas.cache.AppIconCache
import org.yasvara.pentas.cache.BannerBitmapCache
import org.yasvara.pentas.data.PerAppSettingStore
import org.yasvara.pentas.data.fpsstats.FpsStatsCollector
import org.yasvara.pentas.data.fpsstats.FpsStatsRepository
import org.yasvara.pentas.data.settings.TouchSettingsStore
import org.yasvara.pentas.overlay.OverlayState
import org.yasvara.pentas.overlay.Sidebar
import org.yasvara.pentas.overlay.monitor.WidgetOverlay
import org.yasvara.pentas.overlay.tiles.TileRegistry
import org.yasvara.pentas.telemetry.FpsInteractor
import org.yasvara.pentas.telemetry.network.WifiLowLatencyLock
import javax.inject.Inject

/**
 * WindowManager binds one session for the foreground game using
 * `pentas://session/<package>?mode=1&session=<id>`; the bind keeps this process at foreground priority
 * with no notification, and unbinding ends the session.
 */
@AndroidEntryPoint(Service::class)
class SessionService : Hilt_SessionService() {
    @Inject lateinit var session: ActiveSessionStore
    @Inject lateinit var state: OverlayState
    @Inject lateinit var sidebar: Sidebar
    @Inject lateinit var tiles: TileRegistry
    @Inject lateinit var widgets: WidgetOverlay
    @Inject lateinit var tweaks: SessionTweaks
    @Inject lateinit var calls: CallPolicy
    @Inject lateinit var perApp: PerAppSettingStore
    @Inject lateinit var touch: TouchSettingsStore
    @Inject lateinit var fps: FpsInteractor
    @Inject lateinit var stats: FpsStatsCollector
    @Inject lateinit var statsRepo: FpsStatsRepository
    @Inject lateinit var banners: BannerBitmapCache
    @Inject lateinit var icons: AppIconCache

    private val binder = Binder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wifiLock by lazy { WifiLowLatencyLock(this) }
    private val charging by lazy { GameChargingSession(this) }
    private var chargingJob: Job? = null
    private var bound: Uri? = null
    private var statsJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        tiles.init()
        state.onGestureLock = sidebar::setGestureLock
        state.onStatsRecord = ::recordStats
    }

    override fun onBind(intent: Intent): IBinder {
        val uri = intent.data
        val pkg = uri?.takeIf { it.scheme == SCHEME && it.host == HOST }?.lastPathSegment
        if (pkg == null) {
            Log.w(TAG, "Bind without a session: $intent")
            return binder
        }
        bound = uri
        if (session.currentPackage != pkg) start(pkg)
        return binder
    }

    override fun onUnbind(intent: Intent): Boolean {
        // A newer session binds before the old one is dropped; only the current unbind ends it.
        if (intent.data == bound) {
            bound = null
            stop()
        }
        return false
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        sidebar.onConfigurationChanged()
    }

    private fun start(pkg: String) {
        if (session.isLive) stop(switchingGame = true)
        Log.i(TAG, "Start game $pkg")
        session.start(pkg)
        setBoost(true)
        tweaks.apply()
        wifiLock.acquire(pkg)
        touch.startSession(pkg)
        widgets.start()
        calls.start()
        chargingJob = scope.launch {
            val pref = perApp.gameBypass(pkg)
            snapshotFlow { pref.state.value }.collect { charging.setEnabled(it) }
        }
        ioExecutor.execute { perApp.applySession(pkg) }
        sidebar.start(pkg)
    }

    private fun stop(switchingGame: Boolean = false) {
        val pkg = session.currentPackage ?: return
        Log.i(TAG, "Stop $pkg")
        chargingJob?.cancel()
        if (!switchingGame) {
            charging.close()
            touch.stopSession()
        }
        sidebar.end()
        recordStats(false)
        calls.stop()
        widgets.stop()
        wifiLock.release()
        tweaks.restore()
        setBoost(false)
        ioExecutor.execute { perApp.clearSession() }
        fps.reset()
        session.stop()
        (application as? Pentas)?.evictCachesIfNoUi()
    }

    private fun recordStats(on: Boolean) {
        val pkg = session.currentPackage
        if (on && pkg != null && !stats.isRecording.value) {
            val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            fps.start()
            stats.startRecording(pkg, label)
            state.statsRecording.value = true
            statsJob = scope.launch { stats.elapsedSeconds.collect { state.statsSeconds.intValue = it } }
        } else if (!on && stats.isRecording.value) {
            statsJob?.cancel()
            fps.dispose()
            state.statsRecording.value = false
            state.statsSeconds.intValue = 0
            stats.stopRecording()?.let {
                statsRepo.saveSession(it)
                Toast.makeText(this, "Session saved · ${it.durationSec}s", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * The overlay's main thread runs at display priority during a game. Its cpuset is left to
     * the bind: THREAD_GROUP_SYSTEM would join system-background, and nothing moves it back.
     */
    private fun setBoost(on: Boolean) {
        Process.setThreadPriority(if (on) Process.THREAD_PRIORITY_DISPLAY else Process.THREAD_PRIORITY_DEFAULT)
    }

    override fun onDestroy() {
        stop()
        banners.evictAll()
        icons.clear()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        // Finish restoring the old display style before a newly bound service applies its own.
        private val ioExecutor = Dispatchers.IO.limitedParallelism(1).asExecutor()
        private const val TAG = "Pentas"
        const val SCHEME = "pentas"
        const val HOST = "session"
    }
}
