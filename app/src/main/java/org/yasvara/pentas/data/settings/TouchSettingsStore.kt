/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import me.sandai.touchfeature.TouchRequest
import me.sandai.touchfeature.TouchSession
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.data.SettingsIO
import org.yasvara.pentas.session.ActiveSessionStore
import javax.inject.Inject
import javax.inject.Singleton

/** Null fields are inherited. A preset and the two manual tracking controls share thresholds. */
internal data class TouchProfile(
    val reportHz: Int? = null,
    val edge: Int? = null,
    val tolerance: Int? = null,
    val aimSensitivity: Int? = null,
    val tapStability: Int? = null,
    val stable: Boolean? = null,
) {
    val manual get() = tolerance != null || aimSensitivity != null

    fun resolve(defaults: TouchProfile): TouchProfile {
        val preset = stable ?: defaults.stable.takeUnless { manual }
        val sliders = defaults.takeIf { it.stable == null }
        return TouchProfile(
            reportHz = reportHz ?: defaults.reportHz,
            edge = edge ?: defaults.edge,
            tolerance = if (preset != null) null else tolerance ?: sliders?.tolerance,
            aimSensitivity = if (preset != null) null else aimSensitivity ?: sliders?.aimSensitivity,
            tapStability = tapStability ?: defaults.tapStability,
            stable = preset,
        )
    }
}

/** The app and sidebar edit the same sparse preferences. Only the running game submits a request. */
@Singleton
class TouchSettingsStore @Inject constructor(
    private val io: SettingsIO,
    settings: AppSettings,
    private val session: ActiveSessionStore,
) {
    private companion object {
        const val EDGE = "pentas_touch_edge_filter"
        const val STABLE = "pentas_touch_stable"
        const val RATE = "pentas_touch_scan_rate"
        const val TOLERANCE = "pentas_touch_tolerance"
        const val AIM = "pentas_touch_aim_sensitivity"
        const val STABILITY = "pentas_touch_tap_stability"
    }

    private val client = TouchSession()
    private val prefs = settings.observable
    private val enabled = prefs.boolean("pentas_game_touch_defaults", false)
    var defaultsEnabled: Boolean
        get() = enabled.state.value
        set(value) {
            enabled.set(value)
            changed(null)
        }
    val reportRates = client.reportRates.toList()
    var revision by mutableIntStateOf(0)
        private set

    // Game defaults live in Pentas preferences; individual choices keep their existing per-app keys.
    internal fun profile(pkg: String?): TouchProfile {
        fun value(key: String) =
            if (pkg == null) prefs.intState(key, -1).intValue else io.getPerAppInt(key, pkg, -1)
        fun level(key: String, max: Int) = value(key).takeIf { it in 0..max }
        val preset = if (pkg == null) prefs.stringState(STABLE, "").value else io.getPerAppString(STABLE, pkg, "")
        return TouchProfile(
            reportHz = value(RATE).takeIf { it in reportRates },
            edge = level(EDGE, 3),
            tolerance = level(TOLERANCE, 4),
            aimSensitivity = level(AIM, 4),
            tapStability = level(STABILITY, 4),
            stable = preset.toBooleanStrictOrNull(),
        )
    }

    internal fun defaults() = if (defaultsEnabled) profile(null) else TouchProfile()

    fun startSession(pkg: String) {
        if (reportRates.isEmpty()) return
        val resolved = profile(pkg).resolve(defaults())
        client.update(
            TouchRequest(
                resolved.reportHz ?: -1, resolved.edge ?: -1, resolved.tolerance ?: -1,
                resolved.aimSensitivity ?: -1, resolved.tapStability ?: -1,
                when (resolved.stable) { true -> 1; false -> 3; null -> -1 },
            ),
        )
    }

    fun stopSession() = client.close()

    private fun changed(pkg: String?) {
        revision++
        val current = session.currentPackage ?: return
        if (pkg == null || pkg == current) startSession(current)
    }

    private fun set(key: String, pkg: String?, value: Int?) {
        if (pkg == null) prefs.setInt(key, -1, value ?: -1) else io.putPerApp(key, pkg, value)
        changed(pkg)
    }

    fun setStable(pkg: String?, stable: Boolean?) {
        if (pkg == null) prefs.setString(STABLE, "", stable?.toString().orEmpty())
        else io.putPerApp(STABLE, pkg, stable)
        changed(pkg)
    }

    fun setReportHz(pkg: String?, hz: Int?) = set(RATE, pkg, hz)
    fun setEdgeFilter(pkg: String?, level: Int?) = set(EDGE, pkg, level)
    fun setTolerance(pkg: String?, level: Int?) = set(TOLERANCE, pkg, level)
    fun setAimSensitivity(pkg: String?, level: Int?) = set(AIM, pkg, level)
    fun setTapStability(pkg: String?, level: Int?) = set(STABILITY, pkg, level)

    fun removeAll(pkg: String) {
        for (key in listOf(EDGE, STABLE, RATE, TOLERANCE, AIM, STABILITY)) {
            io.putPerApp(key, pkg, null)
        }
        changed(pkg)
    }
}
