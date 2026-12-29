/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.touch

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.ui.theme.PentasTheme
import java.util.Locale

/** Full-screen gesture diagnostics using the motion events Android delivers to this view. */
class TouchDebuggerActivity : ComponentActivity() {

    private var glView: TouchDebuggerGlView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        setContent {
            PentasTheme {
                TouchDebuggerScreen(
                    onGlViewCreated = { view -> glView = view },
                    onExit = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        glView?.onResume()
    }

    override fun onPause() {
        glView?.onPause()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, TouchDebuggerActivity::class.java).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}

private val HudEmerald = Color(0xFF34F5A4)
private val HudAmber = Color(0xFFFFC145)
private val HudCoral = Color(0xFFFF6B81)

@Composable
private fun TouchDebuggerScreen(
    onGlViewCreated: (TouchDebuggerGlView) -> Unit,
    onExit: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    var glViewRef by remember { mutableStateOf<TouchDebuggerGlView?>(null) }
    var metrics by remember { mutableStateOf(TouchLabMetrics()) }
    var showGrid by remember { mutableStateOf(true) }
    var showDots by remember { mutableStateOf(true) }
    var hudHidden by remember { mutableStateOf(false) }

    // Throttled 15 Hz HUD telemetry poll — zero Compose recomposition storms on MotionEvent!
    LaunchedEffect(glViewRef) {
        val view = glViewRef ?: return@LaunchedEffect
        while (true) {
            metrics = view.snapshotMetrics()
            delay(66L)
        }
    }

    val hudGlass = cs.surfaceContainerHigh.copy(alpha = 0.88f)
    val hudOutline = cs.outlineVariant.copy(alpha = 0.48f)

    Box(modifier = Modifier.fillMaxSize()) {
        // 100% edge-to-edge unobstructed Pure-GPU OpenGL ES 3.0 touch surface
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TouchDebuggerGlView(ctx).apply {
                    this.showGrid = showGrid
                    this.showDots = showDots
                    glViewRef = this
                    onGlViewCreated(this)
                }
            },
            update = { view ->
                view.showGrid = showGrid
                view.showDots = showDots
            },
        )

        // Springy M3E morphing HUD capsule kept clear of the 60px left/right edges
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 34.dp, start = 44.dp, end = 44.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            AnimatedContent(
                targetState = hudHidden,
                transitionSpec = {
                    val enter = fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                        scaleIn(
                            initialScale = 0.88f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        )
                    val exit = fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                        scaleOut(
                            targetScale = 0.9f,
                            animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        )
                    (enter togetherWith exit).using(
                        SizeTransform(clip = false) { _, _ ->
                            spring<IntSize>(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            )
                        },
                    )
                },
                label = "TouchLabHudMorph",
            ) { hidden ->
                if (hidden) {
                    CollapsedHudFab(
                        liveHz = metrics.liveHz,
                        gpuFps = metrics.gpuFps,
                        stallCount = metrics.stallCount,
                        hudGlass = hudGlass,
                        hudOutline = hudOutline,
                        onExpand = {
                            haptics.play(HapticToken.TapLight)
                            hudHidden = false
                        },
                    )
                } else {
                    ExpandedHudCapsule(
                        metrics = metrics,
                        showGrid = showGrid,
                        showDots = showDots,
                        hudGlass = hudGlass,
                        hudOutline = hudOutline,
                        onToggleGrid = {
                            haptics.play(HapticToken.TapLight)
                            showGrid = !showGrid
                        },
                        onToggleDots = {
                            haptics.play(HapticToken.TapLight)
                            showDots = !showDots
                        },
                        onClear = {
                            haptics.play(HapticToken.TapLight)
                            glViewRef?.clear()
                            metrics = glViewRef?.snapshotMetrics() ?: TouchLabMetrics()
                        },
                        onHide = {
                            haptics.play(HapticToken.TapLight)
                            hudHidden = true
                        },
                        onExit = {
                            haptics.play(HapticToken.TapLight)
                            onExit()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CollapsedHudFab(
    liveHz: Int,
    gpuFps: Int,
    stallCount: Int,
    hudGlass: Color,
    hudOutline: Color,
    onExpand: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val fpsColor = when {
        gpuFps <= 0 -> cs.onSurfaceVariant
        gpuFps >= 110 -> HudEmerald
        gpuFps >= 60 -> HudAmber
        else -> HudCoral
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(hudGlass)
            .border(1.dp, hudOutline, CircleShape)
            .clickable(onClick = onExpand)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (liveHz > 0) HudEmerald else cs.primary),
        )
        Text(
            text = if (liveHz > 0) "$liveHz Hz" else "— Hz",
            style = num(12.5.sp, 700),
            color = cs.primary,
        )
        if (gpuFps > 0) {
            Text(
                text = "$gpuFps FPS",
                style = num(10.5.sp, 700),
                color = fpsColor,
            )
        }
        if (stallCount > 0) {
            Text(
                text = "S:$stallCount",
                style = num(10.5.sp, 700),
                color = HudCoral,
            )
        }
        Text(
            text = "Lab",
            style = label(11.sp, 600),
            color = cs.onSurface,
        )
    }
}

@Composable
private fun ExpandedHudCapsule(
    metrics: TouchLabMetrics,
    showGrid: Boolean,
    showDots: Boolean,
    hudGlass: Color,
    hudOutline: Color,
    onToggleGrid: () -> Unit,
    onToggleDots: () -> Unit,
    onClear: () -> Unit,
    onHide: () -> Unit,
    onExit: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val capsuleShape = RoundedCornerShape(28.dp)

    Column(
        modifier = Modifier
            .widthIn(max = 328.dp)
            .fillMaxWidth()
            .clip(capsuleShape)
            .background(hudGlass)
            .border(1.dp, hudOutline, capsuleShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // Row 1: Hero tabular-numeral LIVE & PEAK Hz + AVG Δt + fingers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                HeroHzReadout(
                    title = "LIVE",
                    value = if (metrics.liveHz > 0) "${metrics.liveHz}" else "—",
                    color = cs.primary,
                    hero = true,
                )
                HeroHzReadout(
                    title = "PEAK",
                    value = if (metrics.peakHz > 0) "${metrics.peakHz}" else "—",
                    color = HudEmerald,
                    hero = false,
                )
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val fpsColor = when {
                    metrics.gpuFps <= 0 -> cs.onSurfaceVariant
                    metrics.gpuFps >= 110 -> HudEmerald
                    metrics.gpuFps >= 60 -> HudAmber
                    else -> HudCoral
                }
                val fpsText = if (metrics.gpuFps > 0) "${metrics.gpuFps} FPS GPU" else "— FPS GPU"
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(fpsColor.copy(alpha = 0.16f))
                            .border(0.75.dp, fpsColor.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = fpsText,
                            style = num(9.5.sp, 700),
                            color = fpsColor,
                        )
                    }
                }
                val dtSummary = when {
                    metrics.minDtUs > 0 && metrics.maxDtUs > 0 ->
                        "${metrics.activeFingers}F·${metrics.tapCount}T  Δt ${metrics.avgDeltaUs} (${metrics.minDtUs}..${metrics.maxDtUs})µs"
                    metrics.avgDeltaUs > 0 ->
                        "${metrics.activeFingers}F·${metrics.tapCount}T  Δt ${metrics.avgDeltaUs} µs"
                    else -> "${metrics.activeFingers}F·${metrics.tapCount}T  Δt — µs"
                }
                Text(
                    text = dtSummary,
                    style = num(9.5.sp, 500),
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Row 2: Live Touch Quality Telemetry pills (JIT, LIN, STALL, EDGE)
        val jitterText = if (metrics.jitterRmsPx >= 0f) {
            String.format(Locale.US, "%.2f", metrics.jitterRmsPx)
        } else {
            "—"
        }
        val jitterColor = when {
            metrics.jitterRmsPx < 0f -> cs.onSurfaceVariant
            metrics.jitterRmsPx < 1.0f -> HudEmerald
            metrics.jitterRmsPx < 2.5f -> HudAmber
            else -> HudCoral
        }
        val linText = if (metrics.linearityErrorPx >= 0f) {
            String.format(Locale.US, "%.1f", metrics.linearityErrorPx)
        } else {
            "—"
        }
        val linColor = when {
            metrics.linearityErrorPx < 0f -> cs.onSurfaceVariant
            metrics.linearityErrorPx < 3.0f -> HudEmerald
            metrics.linearityErrorPx < 8.0f -> HudAmber
            else -> HudCoral
        }
        val stallColor = if (metrics.stallCount == 0) HudEmerald else HudCoral
        val edgeComplete = metrics.edgeCellsTotal > 0 && metrics.edgeCellsHit >= metrics.edgeCellsTotal
        val edgeColor = if (edgeComplete) HudEmerald else cs.onSurface
        val downText = when {
            metrics.downLatencyUs < 0 -> "—"
            metrics.downLatencyUs < 1000 -> "${metrics.downLatencyUs}"
            else -> String.format(Locale.US, "%.1f", metrics.downLatencyUs / 1000f)
        }
        val downUnit = when {
            metrics.downLatencyUs < 0 -> ""
            metrics.downLatencyUs < 1000 -> "µs"
            else -> "ms"
        }
        val downColor = when {
            metrics.downLatencyUs < 0 -> cs.onSurfaceVariant
            metrics.downLatencyUs <= 4_000 -> HudEmerald
            metrics.downLatencyUs <= 10_000 -> HudAmber
            else -> HudCoral
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TelemetryPill(
                title = "DOWN",
                value = downText,
                unit = downUnit,
                valueColor = downColor,
                modifier = Modifier.weight(1.05f),
            )
            TelemetryPill(
                title = "JIT",
                value = jitterText,
                unit = if (metrics.jitterRmsPx >= 0f) "px" else "",
                valueColor = jitterColor,
                modifier = Modifier.weight(0.95f),
            )
            TelemetryPill(
                title = "LIN",
                value = linText,
                unit = if (metrics.linearityErrorPx >= 0f) "px" else "",
                valueColor = linColor,
                modifier = Modifier.weight(0.9f),
            )
            TelemetryPill(
                title = "STALL",
                value = "${metrics.stallCount}",
                unit = "",
                valueColor = stallColor,
                alert = metrics.stallCount > 0,
                modifier = Modifier.weight(0.8f),
            )
            TelemetryPill(
                title = "EDGE",
                value = "${metrics.edgeCellsHit}/${metrics.edgeCellsTotal}",
                unit = "",
                valueColor = edgeColor,
                modifier = Modifier.weight(1.1f),
            )
        }

        // Compact CLAW telemetry strip when 4+ concurrent fingers detected
        if (metrics.peakConcurrentFingers >= 4) {
            val dropColor = if (metrics.clawDropCount == 0) HudEmerald else HudCoral
            val swapColor = if (metrics.clawSwapCount == 0) HudEmerald else HudCoral
            val minHzText = if (metrics.clawMinFingerHz > 0) "${metrics.clawMinFingerHz}Hz" else "—"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(cs.surfaceContainerHighest.copy(alpha = 0.72f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "CLAW ${metrics.peakConcurrentFingers}F",
                    style = label(8.5.sp, 800),
                    color = cs.primary,
                )
                Text(
                    text = "MIN $minHzText",
                    style = num(9.5.sp, 700),
                    color = cs.onSurface,
                )
                Text(
                    text = "DROP ${metrics.clawDropCount}",
                    style = num(9.5.sp, 700),
                    color = dropColor,
                )
                Text(
                    text = "SWAP ${metrics.clawSwapCount}",
                    style = num(9.5.sp, 700),
                    color = swapColor,
                )
            }
        }

        // Row 3: Pixel edge reachability span
        val xRange = if (metrics.minX >= 0) "${metrics.minX}..${metrics.maxX}" else "—"
        val yRange = if (metrics.minY >= 0) "${metrics.minY}..${metrics.maxY}" else "—"
        val xFull = metrics.minX in 0..1 && metrics.widthPx > 0 && metrics.maxX >= metrics.widthPx - 2
        val yFull = metrics.minY in 0..1 && metrics.heightPx > 0 && metrics.maxY >= metrics.heightPx - 2
        Text(
            text = "X:[$xRange]/${metrics.widthPx}   Y:[$yRange]/${metrics.heightPx}",
            style = num(9.5.sp, 500),
            color = if (xFull && yFull) HudEmerald else cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            M3eActionChip(
                text = "Grid 18×39",
                active = showGrid,
                modifier = Modifier.weight(1.35f),
                onClick = onToggleGrid,
            )
            M3eActionChip(
                text = "Dots",
                active = showDots,
                modifier = Modifier.weight(0.85f),
                onClick = onToggleDots,
            )
            M3eActionChip(
                text = "Clear",
                active = false,
                modifier = Modifier.weight(0.9f),
                onClick = onClear,
            )
            M3eActionChip(
                text = "Hide",
                active = false,
                modifier = Modifier.weight(0.85f),
                onClick = onHide,
            )
            M3eActionChip(
                text = "Exit",
                active = false,
                danger = true,
                modifier = Modifier.weight(0.85f),
                onClick = onExit,
            )
        }
    }
}

@Composable
private fun HeroHzReadout(
    title: String,
    value: String,
    color: Color,
    hero: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    Column {
        Text(
            text = title,
            style = label(8.5.sp, 700),
            color = cs.onSurfaceVariant,
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = num(if (hero) 22.sp else 17.sp, if (hero) 800 else 700),
                color = color,
                maxLines = 1,
            )
            Text(
                text = "Hz",
                style = label(9.sp, 600),
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(bottom = if (hero) 3.dp else 2.dp),
            )
        }
    }
}

@Composable
private fun TelemetryPill(
    title: String,
    value: String,
    unit: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    alert: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val bg = if (alert) {
        cs.errorContainer.copy(alpha = 0.55f)
    } else {
        cs.surfaceContainerHighest.copy(alpha = 0.68f)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = label(8.sp, 700),
            color = cs.onSurfaceVariant,
            maxLines = 1,
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = value,
                style = num(11.sp, 700),
                color = valueColor,
                maxLines = 1,
            )
            if (unit.isNotEmpty()) {
                Text(
                    text = unit,
                    style = label(7.5.sp, 600),
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 0.5.dp),
                )
            }
        }
    }
}

@Composable
private fun M3eActionChip(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val corner by animateDpAsState(
        targetValue = if (active) 18.dp else 10.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "ActionChipCorner",
    )
    val bg by animateColorAsState(
        targetValue = when {
            active -> cs.secondaryContainer
            danger -> cs.errorContainer.copy(alpha = 0.78f)
            else -> cs.surfaceContainerHighest.copy(alpha = 0.62f)
        },
        label = "ActionChipBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            active -> cs.onSecondaryContainer
            danger -> cs.onErrorContainer
            else -> cs.onSurface
        },
        label = "ActionChipFg",
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = label(9.5.sp, 700),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
