/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.tuning

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.yasvara.pentas.lapis.LapisSettings
import org.yasvara.pentas.luwes.LuwesSettings
import org.yasvara.pentas.luwes.LuwesSettings.Engine
import org.yasvara.pentas.luwes.LuwesSettings.Mode
import org.yasvara.pentas.luwes.LuwesSettings.PacingMode
import org.yasvara.pentas.luwes.LuwesSettings.PresentMode
import org.yasvara.pentas.luwes.LuwesSettings.Quality
import org.yasvara.pentas.luwes.LuwesStatus
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.Section
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.SettingRow
import org.yasvara.pentas.ui.kit.SwitchRow
import org.yasvara.pentas.ui.kit.label
import kotlin.math.roundToInt

/**
 * Luwes frame generation for one game: pacing mode (Multiplier or Target FPS), frame generation
 * mode (Extrapolate, Interpolate, Dynamic), HUD protection, motion engine, and Lapis.
 */
@Composable
fun LuwesEditor(pkg: String) {
    val luwes = rememberTuning().luwes()
    val available by produceState(false) { value = luwes.available.await() }
    if (!available) return
    val cs = MaterialTheme.colorScheme
    val hz = remember { luwes.panelHz() }
    var settings by remember(pkg) { mutableStateOf(luwes.settings(pkg)) }
    var lapis by remember(pkg) { mutableStateOf(luwes.lapis(pkg)) }
    var status by remember(pkg) { mutableStateOf<String?>(null) }
    var lapisStatus by remember(pkg) { mutableStateOf<String?>(null) }
    var restart by remember(pkg) { mutableStateOf(false) }
    LaunchedEffect(pkg, settings, lapis) {
        while (true) {
            val polled = withContext(Dispatchers.IO) {
                if (!settings.on) return@withContext Poll()
                val running = luwes.status(pkg).filterNotNull().maxByOrNull { it.state.ordinal }
                val found = luwes.lapisStatus(pkg).filterNotNull().maxByOrNull { it.state.ordinal }
                val lapisWaits = lapis.on && found == null && running?.vulkan == true &&
                    running.state == LuwesStatus.State.RUNNING
                Poll(running?.describe(), found?.describe(), luwes.needsRestart(pkg) || lapisWaits)
            }
            status = polled.luwes
            lapisStatus = polled.lapis
            restart = polled.restart
            delay(1000)
        }
    }
    fun commit(next: LuwesSettings) {
        settings = next
        luwes.set(pkg, next)
    }
    fun commitLapis(next: LapisSettings) {
        lapis = next
        luwes.setLapis(pkg, next)
    }

    Section("Luwes")
    Block(padding = 10.dp) {
        val selectedMult = if (settings.pacing == PacingMode.MULTIPLIER && settings.on) {
            LuwesSettings.effective(settings.multiplier, hz)
        } else {
            LuwesSettings.OFF
        }
        val selectedTarget = if (settings.pacing == PacingMode.TARGET_FPS && settings.on) {
            settings.targetFps
        } else {
            0
        }
        val customPresets = remember(hz) { LuwesSettings.customCadencePresets(hz) }
        val selectedCustom = if (settings.pacing == PacingMode.CUSTOM && settings.on) {
            customPresets.firstOrNull { it.baseFps == settings.targetFps && it.multiplier == settings.multiplier }
        } else {
            null
        }
        val (helpActive, onHelp) = rememberPreviewHelp(
            TunerPreviewSpec.Luwes(
                multiplier = when {
                    !settings.on -> LuwesSettings.OFF
                    settings.pacing == PacingMode.TARGET_FPS -> 2
                    settings.pacing == PacingMode.CUSTOM -> settings.multiplier
                    else -> selectedMult
                },
                extrapolate = settings.mode == Mode.EXTRAPOLATE,
                qualcommAfme = settings.engine == Engine.QUALCOMM,
                panelHz = hz.roundToInt(),
                dynamic = settings.mode == Mode.DYNAMIC,
                targetFps = if (settings.pacing == PacingMode.CUSTOM && settings.on) {
                    settings.targetFps * settings.multiplier
                } else {
                    selectedTarget
                },
                lowLatency = settings.lowLatency,
            ),
        )
        val headerValue = when {
            !settings.on -> null
            settings.pacing == PacingMode.TARGET_FPS ->
                if (settings.capReal) "→ ${settings.targetFps} fps (capped)" else "→ ${settings.targetFps} fps"
            settings.pacing == PacingMode.CUSTOM ->
                "${settings.targetFps} → ${settings.targetFps * settings.multiplier} fps"
            else -> "${selectedMult}× uncapped"
        }
        SettingRow(
            "Frame generation",
            tag = { if (restart) RestartTag() else LiveTag() },
            value = headerValue,
            helpActive = helpActive,
            onHelp = onHelp,
        )
        Segmented(
            listOf(
                "Multiplier" to PacingMode.MULTIPLIER,
                "Target FPS" to PacingMode.TARGET_FPS,
                "Custom" to PacingMode.CUSTOM,
            ),
            selected = settings.pacing,
            onSelect = { nextPacing ->
                if (nextPacing == settings.pacing) return@Segmented
                when (nextPacing) {
                    PacingMode.TARGET_FPS -> {
                        val defaultTarget = LuwesSettings.targetFpsPresets(hz).lastOrNull() ?: 120
                        commit(
                            settings.copy(
                                pacing = PacingMode.TARGET_FPS,
                                multiplier = LuwesSettings.OFF,
                                targetFps = if (settings.on) defaultTarget else 0,
                                capReal = false,
                            ),
                        )
                    }
                    PacingMode.CUSTOM -> {
                        val def = customPresets.lastOrNull()
                        commit(
                            settings.copy(
                                pacing = PacingMode.CUSTOM,
                                multiplier = if (settings.on && def != null) def.multiplier else LuwesSettings.OFF,
                                targetFps = if (settings.on && def != null) def.baseFps else 0,
                                capReal = settings.on && def != null,
                            ),
                        )
                    }
                    PacingMode.MULTIPLIER -> {
                        commit(
                            settings.copy(
                                pacing = PacingMode.MULTIPLIER,
                                multiplier = if (settings.on) LuwesSettings.MIN else LuwesSettings.OFF,
                                targetFps = 0,
                                capReal = false,
                            ),
                        )
                    }
                }
            },
        )
        when (settings.pacing) {
            PacingMode.MULTIPLIER -> {
                Segmented(
                    listOf("Off" to LuwesSettings.OFF) + LuwesSettings.multipliers(hz).map { "$it×" to it },
                    selected = selectedMult,
                    onSelect = { commit(settings.copy(pacing = PacingMode.MULTIPLIER, multiplier = it, targetFps = 0, capReal = false)) },
                )
            }
            PacingMode.TARGET_FPS -> {
                Segmented(
                    listOf("Off" to 0) + LuwesSettings.targetFpsPresets(hz).map { "$it" to it },
                    selected = selectedTarget,
                    onSelect = {
                        commit(
                            settings.copy(
                                pacing = PacingMode.TARGET_FPS,
                                multiplier = LuwesSettings.OFF,
                                targetFps = it,
                                capReal = if (it == 0) false else settings.capReal,
                            ),
                        )
                    },
                )
            }
            PacingMode.CUSTOM -> {
                Segmented(
                    listOf("Off" to null) + customPresets.map { it.label to it },
                    selected = selectedCustom,
                    onSelect = { preset ->
                        if (preset == null) {
                            commit(settings.copy(pacing = PacingMode.CUSTOM, multiplier = LuwesSettings.OFF, targetFps = 0, capReal = false))
                        } else {
                            commit(settings.copy(pacing = PacingMode.CUSTOM, multiplier = preset.multiplier, targetFps = preset.baseFps, capReal = true))
                        }
                    },
                )
            }
        }
        if (settings.on) {
            if (settings.pacing == PacingMode.TARGET_FPS) {
                SwitchRow("Cap real FPS (power)", settings.capReal, { commit(settings.copy(capReal = it)) })
            }
            SettingRow("Mode")
            Segmented(
                listOf(
                    "Extrap" to Mode.EXTRAPOLATE,
                    "Interp" to Mode.INTERPOLATE,
                    "Dynamic" to Mode.DYNAMIC,
                ),
                selected = settings.mode,
                onSelect = { commit(settings.copy(mode = it)) },
            )
            SwitchRow("Low latency", settings.lowLatency, { commit(settings.copy(lowLatency = it)) })
            SettingRow("Flow quality", tag = { LiveTag() })
            Segmented(
                listOf(
                    "Clean" to Quality.CLEAN,
                    "Balanced" to Quality.BALANCED,
                    "Perf" to Quality.PERFORMANCE,
                ),
                selected = settings.quality,
                onSelect = { commit(settings.copy(quality = it)) },
            )
            SettingRow("Min FPS floor", tag = { LiveTag() })
            Segmented(
                listOf("Off" to 0, "20" to 20, "25" to 25, "30" to 30),
                selected = settings.minFps,
                onSelect = { commit(settings.copy(minFps = it)) },
            )
            SettingRow("Present mode")
            Segmented(
                listOf(
                    "Auto" to PresentMode.AUTO,
                    "FIFO" to PresentMode.FIFO,
                    "Mailbox" to PresentMode.MAILBOX,
                    "Relaxed" to PresentMode.FIFO_RELAXED,
                ),
                selected = settings.presentMode,
                onSelect = { commit(settings.copy(presentMode = it)) },
            )
            val surfacePresets = remember(hz) { LuwesSettings.surfaceHzPresets(hz) }
            SettingRow("Surface Hz", tag = { LiveTag() })
            Segmented(
                listOf("Auto" to 0) + surfacePresets.map { "$it" to it },
                selected = settings.surfaceHz,
                onSelect = { commit(settings.copy(surfaceHz = it)) },
            )
            if (luwes.afmeAvailable) {
                SettingRow("Motion engine", tag = { LiveTag() })
                Segmented(
                    listOf("Qualcomm" to Engine.QUALCOMM, "Luwes" to Engine.LUWES),
                    selected = settings.engine,
                    onSelect = { commit(settings.copy(engine = it)) },
                )
            }
            SwitchRow(
                "Lapis",
                lapis.on,
                { commitLapis(luwes.lapis(pkg).copy(mode = if (it) LapisSettings.Mode.AUTO else LapisSettings.Mode.OFF)) },
            )
            if (lapis.on) lapisStatus?.let { Text(it, style = label(11.sp), color = cs.onSurfaceVariant) }
        }
        status?.let { Text(it, style = label(11.sp), color = cs.onSurfaceVariant) }
        if (restart) SettingRow("Applies after restart") {
            val haptics = LocalPentasHaptics.current
            Text(
                "Restart game",
                Modifier.clip(RoundedCornerShape(12.dp))
                    .clickable {
                        haptics.play(HapticToken.WarningAlert)
                        luwes.restart(pkg)
                        restart = false
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                style = label(12.sp, 600), color = cs.primary,
            )
        }
    }
}

private data class Poll(val luwes: String? = null, val lapis: String? = null, val restart: Boolean = false)
