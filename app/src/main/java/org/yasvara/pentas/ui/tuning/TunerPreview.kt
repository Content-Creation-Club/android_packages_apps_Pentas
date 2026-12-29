/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.tuning

import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import kotlin.math.cos
import kotlin.math.sin

/** Edge rejection is illustrated here. Touch Lab measures actual input events. */
@Immutable
data class TunerPreviewSpec(val edgeLevel: Int)

@Stable
class TunerPreviewController {
    var active by mutableStateOf<TunerPreviewSpec?>(null)
        private set

    fun toggle(spec: TunerPreviewSpec) {
        active = if (active == null) spec else null
    }

    fun updateIfActive(spec: TunerPreviewSpec) {
        if (active != null) active = spec
    }

    fun dismiss() {
        active = null
    }
}

val LocalTunerPreview = staticCompositionLocalOf<TunerPreviewController?> { null }

@Composable
fun rememberPreviewHelp(spec: TunerPreviewSpec): Pair<Boolean, (() -> Unit)?> {
    val host = LocalTunerPreview.current ?: return false to null
    SideEffect { host.updateIfActive(spec) }
    return (host.active != null) to { host.toggle(spec) }
}

@Composable
fun TunerPreviewCard(
    controller: TunerPreviewController,
    modifier: Modifier = Modifier,
) {
    val spec = controller.active
    AnimatedVisibility(
        visible = spec != null,
        enter = fadeIn(Kit.fast()) + scaleIn(Kit.fast(), initialScale = 0.96f),
        exit = fadeOut(Kit.fast()) + scaleOut(Kit.fast(), targetScale = 0.96f),
        modifier = modifier,
    ) {
        val active = spec ?: return@AnimatedVisibility
        FloatingPreviewBody(active, onDismiss = controller::dismiss)
    }
}

@Composable
private fun FloatingPreviewBody(spec: TunerPreviewSpec, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var slowMo by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var simTime by remember { mutableFloatStateOf(0f) }

    // Frame clock runs ONLY while this floating card is visible and unpaused.
    LaunchedEffect(paused, slowMo) {
        if (paused) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val dt = ((now - lastNs) / 1_000_000_000f).coerceAtMost(0.05f)
                    simTime += dt * 60f * if (slowMo) 0.25f else 1f
                }
                lastNs = now
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(cs.surface.copy(alpha = 0.97f))
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(24.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "Landscape edge rejection",
                modifier = Modifier.weight(1f),
                style = label(13.sp, 650),
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ControlPill(if (slowMo) "0.25×" else "1×", active = slowMo) { slowMo = !slowMo }
            ControlPill(if (paused) "▶" else "❚❚", active = paused) { paused = !paused }
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(cs.surfaceContainerHigh)
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text("✕", style = label(11.sp, 700), color = cs.onSurface)
            }
        }

        // Flat AOSP Vector Canvas
        Box(
            Modifier
                .fillMaxWidth()
                .height(148.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(cs.surfaceContainerLowest)
                .border(1.dp, cs.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
        ) {
            Canvas(Modifier.matchParentSize()) {
                clipRect { drawTouch(spec, simTime, cs) }
            }
            Text(
                if (spec.edgeLevel == 0) "OFF" else "LEVEL ${spec.edgeLevel}",
                Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(cs.surfaceContainer.copy(alpha = 0.92f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                style = num(9.5.sp, 600),
                color = cs.onSurface,
            )
        }

        Text(
            if (spec.edgeLevel == 0) "Edge rejection is off in this preview."
            else "The shaded areas illustrate where accidental touches are filtered. Actual coverage depends on the screen.",
            style = label(11.sp),
            color = cs.onSurfaceVariant,
            lineHeight = 15.sp,
        )
    }
}

@Composable
private fun ControlPill(text: String, active: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .height(26.dp)
            .clip(CircleShape)
            .background(if (active) cs.primaryContainer else cs.surfaceContainerHigh)
            .let { mod ->
                val haptics = LocalPentasHaptics.current
                mod.clickable(role = Role.Button) {
                    haptics.play(HapticToken.ChipSelect)
                    onClick()
                }
            }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = num(10.sp, 700), color = if (active) cs.onPrimaryContainer else cs.onSurfaceVariant)
    }
}

private fun DrawScope.drawTouch(spec: TunerPreviewSpec, t: Float, cs: ColorScheme) {
    val px = 22.dp.toPx()
    val py = 30.dp.toPx()
    val pw = size.width - px * 2
    val ph = size.height - py - 12.dp.toPx()
    drawRoundRect(cs.surfaceContainerLow, Offset(px, py), Size(pw, ph), CornerRadius(14.dp.toPx()))
    drawRoundRect(cs.outlineVariant, Offset(px, py), Size(pw, ph), CornerRadius(14.dp.toPx()), style = Stroke(1.5.dp.toPx()))

    val zoneW = spec.edgeLevel * 14.dp.toPx()
    if (zoneW > 0f) {
        drawRoundRect(cs.errorContainer, Offset(px + 2f, py + 2f), Size(zoneW, ph - 4f), CornerRadius(12.dp.toPx()))
        drawRoundRect(cs.errorContainer, Offset(px + pw - 2f - zoneW, py + 2f), Size(zoneW, ph - 4f), CornerRadius(12.dp.toPx()))
    }
    // Simulated palm touch on left edge
    drawCircle(if (zoneW >= 10.dp.toPx()) cs.error else cs.tertiary, 6.dp.toPx(), Offset(px + 10.dp.toPx(), py + ph * 0.62f))
    // Active center swipe samples
    val cx = size.width / 2f
    val cy = py + ph / 2f
    for (i in 0 until 8) {
        val a = t * 0.06f - i * 0.28f
        drawCircle(if (i == 0) cs.primary else cs.primaryContainer, if (i == 0) 4.5.dp.toPx() else 2.5.dp.toPx(), Offset(cx + cos(a) * 32.dp.toPx(), cy + sin(a) * 18.dp.toPx()))
    }
}
