/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.monitor

import android.content.Context
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class Field(val key: String, val label: String) {
    FPS("fps", "FPS"),
    CPU("cpu", "CPU"),
    GPU("gpu", "GPU"),
    RAM("ram", "RAM"),
    TEMP("temp", "Temp"),
    BATTERY("battery", "Bat"),
    POWER("power", "W"),
}

enum class Widget(val key: String, val label: String, val fields: List<Field>, val defaults: Set<Field>) {
    CLASSIC(
        "classical", "Classic",
        listOf(Field.FPS, Field.CPU, Field.GPU, Field.RAM, Field.TEMP, Field.POWER),
        setOf(Field.FPS, Field.CPU, Field.GPU, Field.RAM, Field.TEMP),
    ),
    MINI(
        "mini", "Mini",
        listOf(Field.FPS, Field.CPU, Field.GPU, Field.TEMP, Field.POWER, Field.RAM, Field.BATTERY),
        setOf(Field.FPS, Field.CPU, Field.GPU, Field.TEMP),
    ),
    TEMP(
        "temp", "Temperature",
        listOf(Field.CPU, Field.GPU, Field.BATTERY),
        setOf(Field.CPU, Field.GPU, Field.BATTERY),
    ),
}

@Singleton
class WidgetSettings @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("monitor_settings", Context.MODE_PRIVATE)

    private val on = mutableStateMapOf<Widget, Boolean>().apply {
        Widget.entries.forEach { put(it, prefs.getBoolean("${it.key}_monitor_enabled", false)) }
    }
    private val shown = mutableStateMapOf<Pair<Widget, Field>, Boolean>().apply {
        Widget.entries.forEach { w ->
            w.fields.forEach { f -> put(w to f, prefs.getBoolean("${w.key}_show_${f.key}", f in w.defaults)) }
        }
    }
    private val _opacity = mutableFloatStateOf(prefs.getFloat("monitors_opacity", 0.88f))
    // 0 = Top Center (y=0 flush), 1 = Top Left (y=0), 2 = Top Right (y=0), 3 = Free drag
    private val _miniAnchor = mutableIntStateOf(prefs.getInt("mini_anchor", 0))
    private val _showInCapture = mutableStateOf(prefs.getBoolean("monitors_show_in_capture", true))
    private val _lockPosition = mutableStateOf(prefs.getBoolean("monitors_lock_position", false))

    fun enabled(w: Widget) = on[w] == true
    fun setEnabled(w: Widget, value: Boolean) {
        on[w] = value
        prefs.edit { putBoolean("${w.key}_monitor_enabled", value) }
    }

    fun shows(w: Widget, f: Field) = shown[w to f] == true
    fun setShows(w: Widget, f: Field, value: Boolean) {
        shown[w to f] = value
        prefs.edit { putBoolean("${w.key}_show_${f.key}", value) }
    }

    var opacity: Float
        get() = _opacity.floatValue
        set(v) {
            _opacity.floatValue = v
            prefs.edit { putFloat("monitors_opacity", v) }
        }

    var miniAnchor: Int
        get() = _miniAnchor.intValue
        set(v) {
            val c = v.coerceIn(0, 3)
            _miniAnchor.intValue = c
            prefs.edit { putInt("mini_anchor", c) }
        }

    var showInCapture: Boolean
        get() = _showInCapture.value
        set(v) {
            _showInCapture.value = v
            prefs.edit { putBoolean("monitors_show_in_capture", v) }
        }

    /** When false (default), floating HUD widgets can be dragged anytime even with sidebar closed. */
    var lockPosition: Boolean
        get() = _lockPosition.value
        set(v) {
            _lockPosition.value = v
            prefs.edit { putBoolean("monitors_lock_position", v) }
        }

    val count: Int get() = Widget.entries.count(::enabled)
    val needsFps: Boolean
        get() = (enabled(Widget.CLASSIC) && shows(Widget.CLASSIC, Field.FPS)) ||
            (enabled(Widget.MINI) && shows(Widget.MINI, Field.FPS))

    fun position(w: Widget): Pair<Int, Int> {
        val defX = when (w) {
            Widget.CLASSIC -> 24f
            Widget.MINI -> 0f
            Widget.TEMP -> 900f
        }
        val defY = if (w == Widget.MINI) 0f else 108f
        return prefs.getFloat("${w.key}_x", defX).toInt() to prefs.getFloat("${w.key}_y", defY).toInt()
    }

    fun savePosition(w: Widget, x: Int, y: Int) {
        val cx = x.coerceAtLeast(0)
        val cy = y.coerceAtLeast(0)
        prefs.edit { putFloat("${w.key}_x", cx.toFloat()); putFloat("${w.key}_y", cy.toFloat()) }
        if (w == Widget.MINI) miniAnchor = 3
    }
}
