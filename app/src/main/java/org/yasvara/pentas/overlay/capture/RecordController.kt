/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.capture

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.ActivityOptions.LaunchCookie
import android.app.ActivityTaskManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionInfo
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import com.android.systemui.mediaprojection.MediaProjectionCaptureTarget
import dagger.hilt.android.qualifiers.ApplicationContext
import org.yasvara.pentas.R
import org.yasvara.pentas.overlay.OverlayState
import org.yasvara.pentas.session.ActiveSessionStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Start and stop SystemUI's recorder. Game-only capture requires a visible game task.
 */
@Singleton
class RecordController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val state: OverlayState,
    private val session: ActiveSessionStore,
) {
    private val main = Handler(Looper.getMainLooper())
    private val recorder = ComponentName("com.android.systemui", "com.android.systemui.screenrecord.RecordingService")
    private var lastToggle = 0L

    private val projections = context.getSystemService(MediaProjectionManager::class.java)
    private val watcher = object : MediaProjectionManager.Callback() {
        override fun onStart(info: MediaProjectionInfo) = refresh()
        override fun onStop(info: MediaProjectionInfo) = refresh()
    }

    fun connect() {
        projections.addCallback(watcher, main)
        main.post(::refresh)
    }

    fun disconnect() {
        projections.removeCallback(watcher)
    }

    /** Idle: starts recording the game. Recording: stops. */
    fun tap() = if (state.recording.value) stop() else start(gameOnly = true)

    fun start(gameOnly: Boolean) {
        if (state.recording.value || !debounced()) return
        if (projections.activeProjectionInfo != null) {
            Toast.makeText(context, R.string.projection_in_use, Toast.LENGTH_SHORT).show()
            return
        }
        val target = if (gameOnly) gameTarget() else null
        if (gameOnly && target == null) {
            Toast.makeText(context, R.string.game_task_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val intent = Intent(ACTION_START).setComponent(recorder)
                .putExtra("extra_resultCode", Activity.RESULT_OK)
                .putExtra("extra_useAudio", AUDIO_INTERNAL)
                .putExtra("extra_showTaps", false)
            if (target != null) intent.putExtra("extra_captureTarget", target)
            context.startForegroundService(intent)
        }.onFailure { Log.w(TAG, "Screen record start failed", it) }
    }

    fun stop() {
        if (!isRecording() || !debounced()) return
        runCatching { context.startService(Intent(ACTION_STOP).setComponent(recorder)) }
            .onFailure { Log.w(TAG, "Screen record stop failed", it) }
    }

    private fun debounced(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastToggle < DEBOUNCE_MS) return false
        lastToggle = now
        return true
    }

    private fun isRecording(): Boolean {
        val info = projections.activeProjectionInfo ?: return false
        return info.packageName == recorder.packageName && info.userHandle == Process.myUserHandle()
    }

    private fun refresh() {
        val running = isRecording()
        state.recording.value = running
        state.recordingPaused.value = false
        state.recordingSinceMs.longValue = when {
            !running -> 0L
            state.recordingSinceMs.longValue == 0L -> SystemClock.elapsedRealtime()
            else -> state.recordingSinceMs.longValue
        }
    }

    private fun gameTarget(): MediaProjectionCaptureTarget? = runCatching {
        // Use the same path as SystemUI's app selector to attach the cookie to the running
        // activity. Passing a new, unregistered cookie only triggers WM's task-ID fallback.
        val task = session.visibleTask() ?: return@runCatching null
        val cookie = LaunchCookie()
        val options = ActivityOptions.makeBasic().apply { setLaunchCookie(cookie) }
        val result = ActivityTaskManager.getService().startActivityFromRecents(task.taskId, options.toBundle())
        if (result != ActivityManager.START_TASK_TO_FRONT) return@runCatching null
        val confirmed = session.visibleTask() ?: return@runCatching null
        if (confirmed.taskId != task.taskId || !confirmed.containsLaunchCookie(cookie.binder)) {
            return@runCatching null
        }
        MediaProjectionCaptureTarget(cookie, task.taskId)
    }.onFailure { Log.w(TAG, "Unable to select the game for recording", it) }.getOrNull()

    private companion object {
        const val TAG = "Pentas"
        const val ACTION_START = "com.android.systemui.screenrecord.START"
        const val ACTION_STOP = "com.android.systemui.screenrecord.STOP"
        const val DEBOUNCE_MS = 1500L
        /** ScreenRecordingAudioSource.INTERNAL */
        const val AUDIO_INTERNAL = 1
    }
}
