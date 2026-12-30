/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.monitor

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.yasvara.pentas.overlay.overlayParams
import org.yasvara.pentas.overlay.overlayView
import org.yasvara.pentas.telemetry.FpsInteractor
import org.yasvara.pentas.telemetry.TelemetryBus
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.PentasHaptics
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WidgetOverlay @Inject constructor(
    @ApplicationContext private val context: Context,
    val settings: WidgetSettings,
    val bus: TelemetryBus,
    val fps: FpsInteractor,
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val haptics = PentasHaptics.get(context)
    private val views = mutableMapOf<Widget, Pair<View, WindowManager.LayoutParams>>()
    private var scope: CoroutineScope? = null
    private var busOn = false
    private var fpsOn = false

    /** True while the Widgets settings page is open: shows drag outline & unlocks Mini drag. */
    val editing = mutableStateOf(false)
    /** True while Sidebar panel window is visible (kept above widgets in Z-order). */
    val panelOpen = mutableStateOf(false)
    private val configRev = mutableIntStateOf(0)

    /** Windows attached so far. One attached after the sidebar's panel sits above it. */
    var attachments = 0
        private set

    private data class ReconcileKey(
        val enabled: List<Widget>,
        val needFps: Boolean,
        val edit: Boolean,
        val panelOpen: Boolean,
        val locked: Boolean,
        val miniAnchor: Int,
        val configRev: Int,
    )

    fun start() {
        if (scope != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch {
            snapshotFlow {
                ReconcileKey(
                    enabled = Widget.entries.filter(settings::enabled),
                    needFps = settings.needsFps,
                    edit = editing.value,
                    panelOpen = panelOpen.value,
                    locked = settings.lockPosition,
                    miniAnchor = settings.miniAnchor,
                    configRev = configRev.intValue,
                )
            }.collect(::reconcile)
        }
    }

    /** Re-clamps widgets to new display bounds after portrait ↔ landscape rotation. */
    fun onConfigurationChanged() {
        configRev.intValue++
    }

    private fun reconcile(k: ReconcileKey) {
        val any = k.enabled.isNotEmpty()
        if (any != busOn) { busOn = any; if (any) bus.start() else bus.stop() }
        if (k.needFps != fpsOn) { fpsOn = k.needFps; if (k.needFps) fps.start() else fps.dispose() }
        Widget.entries.forEach { w ->
            if (w !in k.enabled) {
                detachWidget(w)
                return@forEach
            }
            val (v, p) = views[w] ?: createWidget(w)
            val docked = w == Widget.MINI && k.miniAnchor != 3
            if (docked) {
                p.gravity = Gravity.TOP or when (k.miniAnchor) {
                    1 -> Gravity.LEFT
                    2 -> Gravity.RIGHT
                    else -> Gravity.CENTER_HORIZONTAL
                }
                p.x = 0
                p.y = 0
            }
            val touchable = k.edit || (!k.panelOpen && !k.locked && !docked)
            val flags = p.flags
            p.flags = if (touchable) flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            else flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            v.visibility = View.VISIBLE
            if (v.isAttachedToWindow) runCatching { wm.updateViewLayout(v, p) } else attach(v, p)
        }
    }

    private fun createWidget(w: Widget): Pair<View, WindowManager.LayoutParams> {
        val (x, y) = settings.position(w)
        val p = overlayParams(touchable = false, gravity = Gravity.TOP or Gravity.LEFT).apply {
            this.x = x
            this.y = y
            fitInsetsTypes = 0
        }
        lateinit var v: View
        v = overlayView(context) {
            WidgetFrame(
                widget = w, overlay = this,
                onDrag = { dx, dy ->
                    if (p.gravity != (Gravity.TOP or Gravity.LEFT)) {
                        val pos = IntArray(2)
                        v.getLocationOnScreen(pos)
                        p.gravity = Gravity.TOP or Gravity.LEFT
                        p.x = pos[0]
                        p.y = pos[1]
                    }
                    p.x += dx.toInt()
                    p.y += dy.toInt()
                    wm.updateViewLayout(v, p)
                },
                onDragEnd = {
                    haptics.play(HapticToken.EdgeSnap)
                    settings.savePosition(w, p.x, p.y)
                },
            )
        }
        return (v to p).also { views[w] = it }
    }

    private fun attach(v: View, p: WindowManager.LayoutParams) {
        if (runCatching { wm.addView(v, p) }.isSuccess) attachments++
    }

    private fun detachView(v: View) {
        runCatching { wm.removeViewImmediate(v) }
    }

    private fun detachWidget(w: Widget) {
        views.remove(w)?.let { (v, _) -> detachView(v) }
    }

    private fun removeAllViews() {
        views.values.forEach { (v, _) -> detachView(v) }
        views.clear()
    }

    fun setVisible(visible: Boolean) {
        views.values.forEach { (v, _) ->
            if (!visible) v.visibility = View.GONE
        }
        if (visible) configRev.intValue++
    }

    fun stop() {
        scope?.cancel(); scope = null
        removeAllViews()
        if (busOn) { busOn = false; bus.stop() }
        if (fpsOn) { fpsOn = false; fps.dispose() }
        editing.value = false
        panelOpen.value = false
    }
}
