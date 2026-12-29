/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.kit

import android.content.Context
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import java.util.concurrent.ConcurrentHashMap

/** UI gestures translated to standard Android vibration effects. */
sealed interface HapticToken {
    /** Ultra-crisp micro-tick (3-5 ms) for light navigation taps, back buttons, and list items. */
    data object TapLight : HapticToken

    /** Mechanical two-stage lock (`LOW_TICK` -> `CLICK`) for segmented controls, chips, and tabs. */
    data object ChipSelect : HapticToken

    /** Pop-up snap (`QUICK_RISE` -> `CLICK`) when a toggle or feature turns ON. */
    data object SwitchOn : HapticToken

    /** Soft power-down drop (`QUICK_FALL` -> `LOW_TICK`) when a toggle or feature turns OFF. */
    data object SwitchOff : HapticToken

    /** Subtle thumb grab (`LOW_TICK` + `TICK`) on slider touch-down, drag start, or long-press lift. */
    data object ThumbGrab : HapticToken

    /** Magnetic snap (`CLICK` -> `LOW_TICK`) when the edge handle or floating widget docks/drops. */
    data object EdgeSnap : HapticToken

    /** Rubber bumper thud (`THUD` -> `TICK`) when a slider hits min/max hardware limits or cross-locks. */
    data object BoundaryLimit : HapticToken

    /** Elastic slingshot release (`QUICK_RISE` -> `CLICK 1.0f`) when the edge handle pulls open the sidebar. */
    data object HandlePullOpen : HapticToken

    /** Soft fold-in (`QUICK_FALL`) when closing the sidebar panel or collapsing a helper card. */
    data object PanelDismiss : HapticToken

    /** Springy card reveal (`QUICK_RISE`) when opening `?` live preview helper or an accordion. */
    data object DrawerExpand : HapticToken

    /** Tri-beat celebration (`TICK` -> `QUICK_RISE` -> `CLICK`) for one-shot actions & saves. */
    data object SuccessCelebration : HapticToken

    /** Double bass thud (`THUD` -> `THUD`) for resets and deletions. */
    data object WarningAlert : HapticToken

    /**
     * Dynamic pitch/amplitude ratchet (`0.0f..1.0f`) for sliders, handle pull tension, and Hz milestones.
     * Quantized into 8 pre-compiled amplitude buckets.
     */
    @JvmInline
    value class SliderStep(val fraction: Float) : HapticToken
}

@Immutable
class PentasHaptics private constructor(context: Context) : HapticFeedback {
    private val preferences =
        context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
    private val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        ?.takeIf { it.hasVibrator() }
    private val touchAttrs = VibrationAttributes.Builder()
        .setUsage(VibrationAttributes.USAGE_TOUCH)
        .build()

    private val supportsRichPrimitives: Boolean = runCatching {
        val supported = vibrator?.arePrimitivesSupported(
            Composition.PRIMITIVE_TICK,
            Composition.PRIMITIVE_CLICK,
            Composition.PRIMITIVE_QUICK_RISE,
            Composition.PRIMITIVE_QUICK_FALL,
            Composition.PRIMITIVE_LOW_TICK,
            Composition.PRIMITIVE_THUD,
        ) ?: return@runCatching false
        supported.isNotEmpty() && supported.all { it }
    }.getOrDefault(false)

    private val supportsBasicTicks: Boolean = runCatching {
        val supported = vibrator?.arePrimitivesSupported(
            Composition.PRIMITIVE_TICK,
            Composition.PRIMITIVE_CLICK,
        ) ?: return@runCatching false
        supported.isNotEmpty() && supported.all { it }
    }.getOrDefault(false)

    /**
     * Pre-compiled effect banks for the 3 intensity tiers (`0` = Soft 0.68x, `1` = Crisp 1.0x, `2` = Strong 1.25x).
     */
    private val tierBanks: Array<TierBank> = Array(3) { tierIdx ->
        val gain = when (tierIdx) {
            0 -> 0.68f
            2 -> 1.25f
            else -> 1.0f
        }
        TierBank(gain)
    }

    private var lastSliderTickUptimeMs: Long = 0L
    private var lastDiscreteUptimeMs: Long = 0L

    /** Shared by the app and overlay, scoped to the current user's app preferences. */
    val intensityLevel: Int
        get() = preferences.getInt(KEY_INTENSITY, LEVEL_CRISP).coerceIn(LEVEL_OFF, LEVEL_STRONG)

    fun setIntensityLevel(level: Int, preview: Boolean = true) {
        val clamped = level.coerceIn(LEVEL_OFF, LEVEL_STRONG)
        preferences.edit { putInt(KEY_INTENSITY, clamped) }
        if (preview && clamped > 0) {
            perform(
                when (clamped) {
                    LEVEL_SOFT -> HapticToken.TapLight
                    LEVEL_STRONG -> HapticToken.SuccessCelebration
                    else -> HapticToken.SwitchOn
                },
                force = true,
            )
        }
    }

    fun perform(token: HapticToken, enabled: Boolean = true, force: Boolean = false) {
        if (!enabled) return
        val motor = vibrator ?: return
        val level = intensityLevel
        if (level <= LEVEL_OFF && !force) return
        val bank = tierBanks[(level - 1).coerceIn(0, 2)]

        val now = SystemClock.uptimeMillis()
        val effect: VibrationEffect = when (token) {
            is HapticToken.SliderStep -> {
                if (!force && now - lastSliderTickUptimeMs < SLIDER_COOLDOWN_MS) return
                lastSliderTickUptimeMs = now
                val bucket = (token.fraction.coerceIn(0f, 1f) * 7f).toInt().coerceIn(0, 7)
                bank.sliderBuckets[bucket]
            }
            HapticToken.BoundaryLimit -> {
                if (!force && now - lastDiscreteUptimeMs < BOUNDARY_COOLDOWN_MS) return
                lastDiscreteUptimeMs = now
                lastSliderTickUptimeMs = now
                bank.boundaryLimit
            }
            else -> {
                if (!force && now - lastDiscreteUptimeMs < DISCRETE_COOLDOWN_MS) return
                lastDiscreteUptimeMs = now
                bank.forToken(token)
            }
        }

        runCatching { motor.vibrate(effect, touchAttrs) }
    }

    /** Name the UI call sites use. */
    fun play(token: HapticToken, enabled: Boolean = true, force: Boolean = false) {
        perform(token, enabled, force)
    }

    /**
     * Bridges standard Compose `LocalHapticFeedback.current.performHapticFeedback(...)` calls
     * into [PentasHaptics] so Material 3 and custom components use the same intensity.
     */
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        val token = when (hapticFeedbackType) {
            HapticFeedbackType.LongPress -> HapticToken.ThumbGrab
            HapticFeedbackType.TextHandleMove -> HapticToken.DrawerExpand
            HapticFeedbackType.ToggleOn -> HapticToken.SwitchOn
            HapticFeedbackType.ToggleOff -> HapticToken.SwitchOff
            HapticFeedbackType.Confirm -> HapticToken.SuccessCelebration
            HapticFeedbackType.Reject -> HapticToken.WarningAlert
            HapticFeedbackType.GestureThresholdActivate -> HapticToken.HandlePullOpen
            HapticFeedbackType.GestureEnd -> HapticToken.EdgeSnap
            HapticFeedbackType.SegmentFrequentTick -> HapticToken.SliderStep(0.55f)
            else -> HapticToken.ChipSelect
        }
        perform(token)
    }

    private inner class TierBank(private val gain: Float) {
        private fun s(base: Float): Float = (base * gain).coerceIn(0.10f, 1.0f)

        val tapLight: VibrationEffect = composeEffect(VibrationEffect.EFFECT_TICK) {
            addPrimitive(Composition.PRIMITIVE_TICK, s(0.52f))
        }

        val chipSelect: VibrationEffect = composeEffect(VibrationEffect.EFFECT_CLICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_LOW_TICK, s(0.42f))
                addPrimitive(Composition.PRIMITIVE_CLICK, s(0.76f), 11)
            } else {
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.45f))
                addPrimitive(Composition.PRIMITIVE_CLICK, s(0.76f), 11)
            }
        }

        val switchOn: VibrationEffect = composeEffect(VibrationEffect.EFFECT_CLICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_QUICK_RISE, s(0.62f))
                addPrimitive(Composition.PRIMITIVE_CLICK, s(0.94f), 16)
            } else {
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.55f))
                addPrimitive(Composition.PRIMITIVE_CLICK, s(0.95f), 16)
            }
        }

        val switchOff: VibrationEffect = composeEffect(VibrationEffect.EFFECT_TICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_QUICK_FALL, s(0.56f))
                addPrimitive(Composition.PRIMITIVE_LOW_TICK, s(0.44f), 14)
            } else {
                addPrimitive(Composition.PRIMITIVE_CLICK, s(0.55f))
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.35f), 14)
            }
        }

        val thumbGrab: VibrationEffect = composeEffect(VibrationEffect.EFFECT_TICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_LOW_TICK, s(0.48f))
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.66f), 10)
            } else {
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.65f))
            }
        }

        val edgeSnap: VibrationEffect = composeEffect(VibrationEffect.EFFECT_CLICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_CLICK, s(0.78f))
                addPrimitive(Composition.PRIMITIVE_LOW_TICK, s(0.40f), 14)
            } else {
                addPrimitive(Composition.PRIMITIVE_CLICK, s(0.78f))
            }
        }

        val boundaryLimit: VibrationEffect = composeEffect(VibrationEffect.EFFECT_HEAVY_CLICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_THUD, s(0.90f))
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.52f), 18)
            } else {
                addPrimitive(Composition.PRIMITIVE_CLICK, s(1.0f))
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.60f), 18)
            }
        }

        val handlePullOpen: VibrationEffect = composeEffect(VibrationEffect.EFFECT_HEAVY_CLICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_QUICK_RISE, s(0.74f))
                addPrimitive(Composition.PRIMITIVE_CLICK, s(1.0f), 14)
            } else {
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.65f))
                addPrimitive(Composition.PRIMITIVE_CLICK, s(1.0f), 14)
            }
        }

        val panelDismiss: VibrationEffect = composeEffect(VibrationEffect.EFFECT_TICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_QUICK_FALL, s(0.48f))
            } else {
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.42f))
            }
        }

        val drawerExpand: VibrationEffect = composeEffect(VibrationEffect.EFFECT_TICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_QUICK_RISE, s(0.52f))
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.68f), 12)
            } else {
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.62f))
            }
        }

        val successCelebration: VibrationEffect = composeEffect(VibrationEffect.EFFECT_DOUBLE_CLICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.50f))
                addPrimitive(Composition.PRIMITIVE_QUICK_RISE, s(0.78f), 24)
                addPrimitive(Composition.PRIMITIVE_CLICK, s(1.0f), 20)
            } else {
                addPrimitive(Composition.PRIMITIVE_TICK, s(0.55f))
                addPrimitive(Composition.PRIMITIVE_CLICK, s(0.85f), 26)
                addPrimitive(Composition.PRIMITIVE_CLICK, s(1.0f), 22)
            }
        }

        val warningAlert: VibrationEffect = composeEffect(VibrationEffect.EFFECT_DOUBLE_CLICK) {
            if (supportsRichPrimitives) {
                addPrimitive(Composition.PRIMITIVE_THUD, s(0.85f))
                addPrimitive(Composition.PRIMITIVE_THUD, s(1.0f), 42)
            } else {
                addPrimitive(Composition.PRIMITIVE_CLICK, s(0.90f))
                addPrimitive(Composition.PRIMITIVE_CLICK, s(1.0f), 42)
            }
        }

        val sliderBuckets: Array<VibrationEffect> = Array(8) { idx ->
            val rawScale = 0.28f + (idx / 7f) * 0.62f
            composeEffect(VibrationEffect.EFFECT_TICK) {
                addPrimitive(Composition.PRIMITIVE_TICK, s(rawScale))
            }
        }

        fun forToken(token: HapticToken): VibrationEffect = when (token) {
            HapticToken.TapLight -> tapLight
            HapticToken.ChipSelect -> chipSelect
            HapticToken.SwitchOn -> switchOn
            HapticToken.SwitchOff -> switchOff
            HapticToken.ThumbGrab -> thumbGrab
            HapticToken.EdgeSnap -> edgeSnap
            HapticToken.BoundaryLimit -> boundaryLimit
            HapticToken.HandlePullOpen -> handlePullOpen
            HapticToken.PanelDismiss -> panelDismiss
            HapticToken.DrawerExpand -> drawerExpand
            HapticToken.SuccessCelebration -> successCelebration
            HapticToken.WarningAlert -> warningAlert
            is HapticToken.SliderStep -> sliderBuckets[(token.fraction.coerceIn(0f, 1f) * 7f).toInt().coerceIn(0, 7)]
        }

        private inline fun composeEffect(
            fallbackPredefined: Int,
            block: Composition.() -> Unit,
        ): VibrationEffect {
            return if (supportsRichPrimitives || supportsBasicTicks) {
                runCatching {
                    VibrationEffect.startComposition().apply(block).compose()
                }.getOrElse {
                    VibrationEffect.createPredefined(fallbackPredefined)
                }
            } else {
                VibrationEffect.createPredefined(fallbackPredefined)
            }
        }
    }

    companion object {
        private const val KEY_INTENSITY = "pentas_haptics_intensity"

        const val LEVEL_OFF = 0
        const val LEVEL_SOFT = 1
        const val LEVEL_CRISP = 2
        const val LEVEL_STRONG = 3

        private const val SLIDER_COOLDOWN_MS = 13L
        private const val DISCRETE_COOLDOWN_MS = 18L
        private const val BOUNDARY_COOLDOWN_MS = 28L

        private val instances = ConcurrentHashMap<Context, PentasHaptics>(1)

        fun get(context: Context): PentasHaptics {
            val app = context.applicationContext
            return instances.getOrPut(app) { PentasHaptics(app) }
        }
    }
}

val LocalPentasHaptics = staticCompositionLocalOf<PentasHaptics> {
    error("Pentas haptics are not provided")
}

@Composable
fun rememberPentasHaptics(): PentasHaptics {
    val context = LocalContext.current
    return remember(context) { PentasHaptics.get(context) }
}
