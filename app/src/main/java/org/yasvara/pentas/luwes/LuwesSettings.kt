/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.luwes

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Luwes, per game: how extra frames are scheduled (multiplier, target FPS, or custom base cadence),
 * how they are generated (extrapolate, interpolate, or dynamic), low-latency pacing, present mode,
 * minimum real-FPS bypass floor, optical-flow quality preset, per-app surface refresh rate hint,
 * and whose motion estimation makes them.
 *
 * On the wire this is the Luwes section of the game's framefx channel
 * (frameworks/libs/framefx/include/framefx/channel.h, "Luwes section v1"). Off is no section,
 * so a game with nothing else on is not armed at all.
 */
data class LuwesSettings(
    val multiplier: Int = OFF,
    val mode: Mode = Mode.EXTRAPOLATE,
    val engine: Engine = Engine.QUALCOMM,
    val pacing: PacingMode = PacingMode.MULTIPLIER,
    val targetFps: Int = 0,
    val capReal: Boolean = false,
    val lowLatency: Boolean = false,
    val presentMode: PresentMode = PresentMode.AUTO,
    val minFps: Int = 0,
    val quality: Quality = Quality.BALANCED,
    val surfaceHz: Int = 0,
) {
    enum class Mode(val wire: Int) {
        /** The real frame first, generated ones projected past it: no added latency. */
        EXTRAPOLATE(0),

        /** Generated frames between the last two real ones: smoother, one interval later. */
        INTERPOLATE(1),

        /** Switches cleanly between Interpolate and Extrapolate with 1-frame real-only bridges. */
        DYNAMIC(2),
    }

    enum class Engine {
        /** Qualcomm's AFME on Adreno's optical flow hardware, where the device has it. */
        QUALCOMM,

        /** Luwes's own block search, on any GPU. */
        LUWES,
    }

    enum class PacingMode {
        /** Pure frame insertion (2×–4×) without capping the game's real render rate. */
        MULTIPLIER,

        /** Generate frames to fill up to a target display FPS, with optional real-FPS cap. */
        TARGET_FPS,

        /** Explicit base FPS cap + multiplier cadence (e.g. 40 base × 3 = 120 fps). */
        CUSTOM,
    }

    enum class PresentMode(val wire: Int) {
        AUTO(0),
        FIFO(1),
        MAILBOX(2),
        FIFO_RELAXED(3),
    }

    enum class Quality(val wire: Int) {
        BALANCED(0),
        CLEAN(1),
        PERFORMANCE(2),
    }

    data class CadencePreset(val baseFps: Int, val multiplier: Int) {
        val outputFps: Int get() = baseFps * multiplier
        val label: String get() = "$baseFps→$outputFps"
    }

    val on: Boolean
        get() = when (pacing) {
            PacingMode.MULTIPLIER -> multiplier in MIN..MAX
            PacingMode.TARGET_FPS -> targetFps in MIN_TARGET_FPS..MAX_TARGET_FPS
            PacingMode.CUSTOM -> multiplier in MIN..MAX && targetFps in MIN_BASE_CAP_FPS..MAX_BASE_CAP_FPS
        }

    /** The channel section; empty removes it. */
    fun encode(): ByteArray {
        if (!on) return ByteArray(0)
        val isTarget = pacing == PacingMode.TARGET_FPS
        val isCustom = pacing == PacingMode.CUSTOM
        val flags = (if (engine == Engine.LUWES) FLAG_OWN else 0) or
            (if (isTarget) FLAG_PACING_TARGET else 0) or
            (if ((isTarget && capReal) || isCustom) FLAG_CAP_REAL else 0) or
            (if (lowLatency) FLAG_LOW_LATENCY else 0) or
            ((presentMode.wire and 0x3) shl PRESENT_MODE_SHIFT)
        val wireMinFps = if (minFps in MIN_FLOOR_FPS..MAX_FLOOR_FPS) minFps else 0
        val wireSurfaceHz = if (surfaceHz in MIN_TARGET_FPS..MAX_TARGET_FPS) surfaceHz else 0
        return byteArrayOf(
            MAJOR.toByte(),
            (if (isTarget) 0 else multiplier).toByte(),
            mode.wire.toByte(),
            flags.toByte(),
            (if (isTarget || isCustom) targetFps else 0).toByte(),
            wireMinFps.toByte(),
            quality.wire.toByte(),
            wireSurfaceHz.toByte(),
        )
    }

    companion object {
        const val SECTION_ID = 1
        const val OFF = 0
        const val MIN = 2
        const val MAX = 4
        const val MIN_TARGET_FPS = 30
        const val MAX_TARGET_FPS = 240
        const val MIN_BASE_CAP_FPS = 20
        const val MAX_BASE_CAP_FPS = 120
        const val MIN_FLOOR_FPS = 15
        const val MAX_FLOOR_FPS = 60

        /** Lowest real frame rate generation runs from. */
        const val MIN_BASE_FPS = 30f

        private const val SIZE = 8
        private const val MAJOR = 1
        private const val FLAG_LEGACY0 = 1
        private const val FLAG_OWN = 2
        private const val FLAG_PACING_TARGET = 4
        private const val FLAG_CAP_REAL = 8
        private const val FLAG_LOW_LATENCY = 16
        private const val PRESENT_MODE_SHIFT = 5
        private const val FLAG_PRESENT_MODE_MASK = 3 shl PRESENT_MODE_SHIFT
        private const val ALL_FLAGS = FLAG_LEGACY0 or FLAG_OWN or FLAG_PACING_TARGET or
            FLAG_CAP_REAL or FLAG_LOW_LATENCY or FLAG_PRESENT_MODE_MASK

        /** Strict, like the engine: anything but a well-formed section reads as off. */
        fun decode(bytes: ByteArray?): LuwesSettings {
            if (bytes == null || bytes.size != SIZE || bytes[0].toInt() != MAJOR) return LuwesSettings()
            val multiplier = bytes[1].toInt() and 0xff
            val mode = Mode.entries.firstOrNull { it.wire == (bytes[2].toInt() and 0xff) }
            val flags = bytes[3].toInt() and 0xff
            val targetFps = bytes[4].toInt() and 0xff
            val minFps = bytes[5].toInt() and 0xff
            val quality = Quality.entries.firstOrNull { it.wire == (bytes[6].toInt() and 0xff) }
            val surfaceHz = bytes[7].toInt() and 0xff
            if (mode == null || quality == null || (flags and ALL_FLAGS.inv()) != 0) {
                return LuwesSettings()
            }
            if (minFps != 0 && minFps !in MIN_FLOOR_FPS..MAX_FLOOR_FPS) return LuwesSettings()
            if (surfaceHz != 0 && surfaceHz !in MIN_TARGET_FPS..MAX_TARGET_FPS) return LuwesSettings()
            val isTarget = (flags and FLAG_PACING_TARGET) != 0
            val capReal = (flags and FLAG_CAP_REAL) != 0
            val pacing = when {
                isTarget -> {
                    if (multiplier != 0 || targetFps !in MIN_TARGET_FPS..MAX_TARGET_FPS) return LuwesSettings()
                    PacingMode.TARGET_FPS
                }
                capReal -> {
                    if (multiplier !in MIN..MAX || targetFps !in MIN_BASE_CAP_FPS..MAX_BASE_CAP_FPS) {
                        return LuwesSettings()
                    }
                    PacingMode.CUSTOM
                }
                else -> {
                    if (multiplier !in MIN..MAX || targetFps != 0) return LuwesSettings()
                    PacingMode.MULTIPLIER
                }
            }
            val pmWire = (flags and FLAG_PRESENT_MODE_MASK) ushr PRESENT_MODE_SHIFT
            val presentMode = PresentMode.entries.firstOrNull { it.wire == pmWire } ?: PresentMode.AUTO
            return LuwesSettings(
                multiplier = if (isTarget) OFF else multiplier,
                mode = mode,
                engine = if ((flags and FLAG_OWN) != 0) Engine.LUWES else Engine.QUALCOMM,
                pacing = pacing,
                targetFps = if (isTarget || pacing == PacingMode.CUSTOM) targetFps else 0,
                capReal = capReal,
                lowLatency = (flags and FLAG_LOW_LATENCY) != 0,
                presentMode = presentMode,
                minFps = minFps,
                quality = quality,
                surfaceHz = surfaceHz,
            )
        }

        /** Multipliers worth offering on a [hz] panel: the base never drops under 30 fps. */
        fun multipliers(hz: Float): List<Int> = (MIN..MAX).filter { hz / it >= MIN_BASE_FPS - 1e-3f }

        /** Target FPS presets supported by a [hz] panel. */
        fun targetFpsPresets(hz: Float): List<Int> {
            val ceiling = hz.roundToInt().coerceIn(MIN_TARGET_FPS, MAX_TARGET_FPS)
            val base = listOf(60, 90, 120, 144).filter { it <= ceiling }
            return if (base.isEmpty() || base.last() < ceiling) (base + ceiling).distinct() else base
        }

        /** Custom base + multiplier cadence presets supported by a [hz] panel. */
        fun customCadencePresets(hz: Float): List<CadencePreset> {
            val ceiling = hz.roundToInt() + 1
            return listOf(
                CadencePreset(30, 3), // 30 -> 90
                CadencePreset(45, 2), // 45 -> 90
                CadencePreset(40, 3), // 40 -> 120
                CadencePreset(60, 2), // 60 -> 120
            ).filter { it.outputFps <= ceiling }
        }

        /** Per-app surface refresh-rate hints supported by a [hz] panel. */
        fun surfaceHzPresets(hz: Float): List<Int> {
            val ceiling = hz.roundToInt()
            return listOf(60, 90, 120, 144).filter { it <= ceiling + 1 }
        }

        /** What the engine runs for [multiplier] on a [hz] panel; 1 means none. */
        fun effective(multiplier: Int, hz: Float): Int {
            var m = multiplier.coerceIn(1, MAX)
            while (m > 1 && hz / m < MIN_BASE_FPS - 1e-3f) m--
            return m
        }

        /** "45 → 135": the game's held rate and what reaches the panel. */
        fun cadence(multiplier: Int, hz: Float): String = "${fps(hz / multiplier)} → ${fps(hz)}"

        /** A frame rate as short as it is exact: 135, 67.5, 33.75. */
        fun fps(value: Float): String =
            String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
    }
}
