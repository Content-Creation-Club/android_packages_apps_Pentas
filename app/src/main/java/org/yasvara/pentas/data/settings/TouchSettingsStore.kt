/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data.settings

import org.yasvara.pentas.data.SettingsIO
import javax.inject.Inject
import javax.inject.Singleton

/** Per-game preferences. A missing scan-rate override follows the system setting. */
@Singleton
class TouchSettingsStore @Inject constructor(private val io: SettingsIO) {

    companion object {
        const val KEY_TOUCH_EDGE_FILTER_V2 = "pentas_touch_edge_filter"
        const val KEY_TOUCH_STABLE = "pentas_touch_stable"
        const val KEY_TOUCH_SCAN_RATE = "pentas_touch_scan_rate"
        const val KEY_TOUCH_UP_THRESHOLD = "pentas_touch_up_threshold"
        const val KEY_TOUCH_TOLERANCE = "pentas_touch_tolerance"
        const val KEY_TOUCH_AIM_SENSITIVITY = "pentas_touch_aim_sensitivity"
        const val KEY_TOUCH_TAP_STABILITY = "pentas_touch_tap_stability"
        const val KEY_TOUCH_EXPERT_MODE = "pentas_touch_expert_mode"

        const val DEFAULT_TUNE_LEVEL = 2
        const val MIN_TUNE_LEVEL = 0
        const val MAX_TUNE_LEVEL = 4

        const val DEFAULT_EXPERT_MODE = 1
        const val MIN_EXPERT_MODE = 1
        const val MAX_EXPERT_MODE = 3
    }

    fun scanRateHz(pkg: String): Int =
        when (val hz = io.getPerAppInt(KEY_TOUCH_SCAN_RATE, pkg, 0)) {
            240, 480 -> hz
            else -> 0
        }

    fun setScanRateHz(pkg: String, hz: Int) =
        io.putPerApp(KEY_TOUCH_SCAN_RATE, pkg, hz.takeIf { it == 240 || it == 480 })

    fun stable(pkg: String) = io.getPerAppBoolean(KEY_TOUCH_STABLE, pkg, false)
    fun setStable(pkg: String, v: Boolean) = io.putPerApp(KEY_TOUCH_STABLE, pkg, v)

    fun edgeFilter(pkg: String) =
        io.getPerAppInt(KEY_TOUCH_EDGE_FILTER_V2, pkg, 0).coerceIn(0, 3)

    fun setEdgeFilter(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_EDGE_FILTER_V2, pkg, level.coerceIn(0, 3))

    fun upThreshold(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_UP_THRESHOLD, pkg, DEFAULT_TUNE_LEVEL)
            .coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL)

    fun setUpThreshold(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_UP_THRESHOLD, pkg, level.coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL))

    fun tolerance(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_TOLERANCE, pkg, DEFAULT_TUNE_LEVEL)
            .coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL)

    fun setTolerance(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_TOLERANCE, pkg, level.coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL))

    fun aimSensitivity(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_AIM_SENSITIVITY, pkg, DEFAULT_TUNE_LEVEL)
            .coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL)

    fun setAimSensitivity(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_AIM_SENSITIVITY, pkg, level.coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL))

    fun tapStability(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_TAP_STABILITY, pkg, DEFAULT_TUNE_LEVEL)
            .coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL)

    fun setTapStability(pkg: String, level: Int) =
        io.putPerApp(KEY_TOUCH_TAP_STABILITY, pkg, level.coerceIn(MIN_TUNE_LEVEL, MAX_TUNE_LEVEL))

    fun expertMode(pkg: String): Int =
        io.getPerAppInt(KEY_TOUCH_EXPERT_MODE, pkg, DEFAULT_EXPERT_MODE)
            .coerceIn(MIN_EXPERT_MODE, MAX_EXPERT_MODE)

    fun setExpertMode(pkg: String, preset: Int) =
        io.putPerApp(KEY_TOUCH_EXPERT_MODE, pkg, preset.coerceIn(MIN_EXPERT_MODE, MAX_EXPERT_MODE))

    fun resetFineTuning(pkg: String) = listOf(
        KEY_TOUCH_UP_THRESHOLD,
        KEY_TOUCH_TOLERANCE,
        KEY_TOUCH_AIM_SENSITIVITY,
        KEY_TOUCH_TAP_STABILITY,
        KEY_TOUCH_EXPERT_MODE,
    ).forEach { io.putPerApp(it, pkg, null) }

    fun removeAll(pkg: String) {
        resetFineTuning(pkg)
        io.putPerApp(KEY_TOUCH_EDGE_FILTER_V2, pkg, null)
        io.putPerApp(KEY_TOUCH_STABLE, pkg, null)
        io.putPerApp(KEY_TOUCH_SCAN_RATE, pkg, null)
    }
}
