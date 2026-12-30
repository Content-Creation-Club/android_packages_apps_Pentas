/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.tuning

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.yasvara.pentas.R
import org.yasvara.pentas.data.AngleDriver
import org.yasvara.pentas.data.RenderResolutionState
import org.yasvara.pentas.data.settings.TouchProfile
import org.yasvara.pentas.touch.RateMeter
import org.yasvara.pentas.touch.TouchDebuggerActivity
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.SettingRow
import org.yasvara.pentas.ui.kit.Slider
import org.yasvara.pentas.ui.kit.SwitchRow
import org.yasvara.pentas.ui.kit.Sym
import org.yasvara.pentas.ui.kit.Tag
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

private val RENDER_PRESETS = listOf(
    "Default" to 1f, "75%" to 0.75f, "65%" to 0.65f, "50%" to 0.5f, "35%" to 0.35f,
)

@Composable fun LiveTag() = Tag("Live")
@Composable fun RestartTag() = Tag("Restart", warn = true)

// ── graphics ──────────────────────────────────────────────────────────────

@Composable
fun GraphicsEditor(pkg: String, game: Boolean = true) {
    val t = rememberTuning()
    val ctx = LocalContext.current
    val perApp = t.perApp()
    val scope = rememberCoroutineScope()
    var resolution by remember(pkg) { mutableStateOf<RenderResolutionState?>(null) }
    var scale by remember(pkg) { mutableFloatStateOf(1f) }
    var applying by remember(pkg) { mutableStateOf(false) }
    var resolutionError by remember(pkg) { mutableStateOf<String?>(null) }
    val screen = remember {
        val b = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        max(b.width(), b.height()) to min(b.width(), b.height())
    }
    LaunchedEffect(pkg, game) {
        if (game) {
            val state = withContext(Dispatchers.IO) { perApp.resolutionState(pkg) }
            resolution = state
            scale = state.scale
        }
    }
    // GameManager calls are binder calls: apply off main, then show what actually took.
    fun commit(f: Float) {
        if (resolution?.available != true || applying) return
        applying = true
        scope.launch {
            val target = (f * 100).roundToInt() / 100f
            val state = perApp.setResolution(pkg, target)
            resolution = state
            scale = state.scale
            resolutionError = if (state.available && scale != target) "Couldn’t apply render scale." else null
            applying = false
        }
    }

    if (game) Block(padding = 10.dp) {
        val state = resolution
        val ready = state?.available == true && !applying
        SettingRow("Render scale", tag = {
            when {
                state == null -> Tag("Checking")
                !state.available -> Tag("Unavailable", warn = true)
                applying -> Tag("Applying")
                else -> RestartTag()
            }
        }, value = if (state?.available == true && scale < 1f) "%.2f×".format(scale) else null)
        if (state?.available == true) {
            ScaleFigure(scale, screen)
            Segmented(
                RENDER_PRESETS,
                selected = RENDER_PRESETS.firstOrNull { abs(it.second - scale) < 0.005f }?.second ?: 0f,
                onSelect = { if (ready) commit(it) },
            )
            Slider(scale, { scale = it }, range = 0.25f..1f, steps = 14, onCommit = ::commit,
                description = "Render scale", enabled = ready)
        }
        if (state != null) Text(
            resolutionError ?: state.unavailableReason
                ?: "Lowering the scale uses Android’s Custom mode. Your Pentas mode still guides automatic scheduling. Restart the game to apply the scale.",
            style = label(11.sp),
            color = if (resolutionError == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
    }
    if (perApp.displayStyles.size > 1) Block(padding = 10.dp) {
        var style by remember(pkg) { mutableIntStateOf(perApp.displayStyle(pkg)) }
        SettingRow("Display color", tag = { LiveTag() })
        Segmented(
            perApp.displayStyles,
            selected = style, onSelect = { style = it; perApp.setDisplayStyle(pkg, it) },
        )
    }
    if (!game) return
    val angle = t.angle()
    if (angle.available) {
        Block(padding = 10.dp) {
            var api by remember(pkg) { mutableStateOf(angle.get(pkg)) }
            SettingRow("GLES driver", tag = { RestartTag() })
            Segmented(
                listOf("Default" to AngleDriver.DEFAULT, "ANGLE" to AngleDriver.ANGLE, "Native" to AngleDriver.NATIVE),
                selected = api, onSelect = { api = it; angle.set(pkg, it) },
            )
        }
    }
}

/** Screen and drawn buffer as nested rectangles, sized to scale. */
@Composable
private fun ScaleFigure(scale: Float, screen: Pair<Int, Int>) {
    val cs = MaterialTheme.colorScheme
    val (w, h) = screen
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.height(54.dp).fillMaxWidth(0.42f).clip(RoundedCornerShape(6.dp))
            .border(1.5.dp, cs.outline, RoundedCornerShape(6.dp)), contentAlignment = Alignment.TopStart) {
            val s = scale.coerceAtMost(1f)
            Box(Modifier.fillMaxWidth(s).fillMaxHeight(s).clip(RoundedCornerShape(4.dp)).background(cs.primary.copy(alpha = 0.55f)))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Screen  ${w}×$h", style = num(11.sp, 500), color = cs.onSurfaceVariant)
            val size = if (scale == 1f) "Default" else "Scaled  ${(w * scale).roundToInt()}×${(h * scale).roundToInt()}"
            Text(size, style = num(11.sp, 600), color = cs.onSurface)
        }
    }
}

// ── touch ─────────────────────────────────────────────────────────────────

@Composable
fun TouchEditor(
    pkg: String?,
    pad: Boolean,
    onPadTouching: (Boolean) -> Unit = {},
) {
    val touch = rememberTuning().touch()
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val selected = remember(pkg, touch.revision) { touch.profile(pkg) }
    val defaults = if (pkg == null) TouchProfile() else touch.defaults()
    val effective = selected.resolve(defaults)
    if (pad) Block(padding = 6.dp) {
        TouchPad(
            targetHz = effective.reportHz ?: 0,
            onPadTouching = onPadTouching,
        )
    }
    Block(padding = 6.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cs.primaryContainer.copy(alpha = 0.22f))
                .clickable {
                    haptics.play(HapticToken.ChipSelect)
                    TouchDebuggerActivity.start(ctx)
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Sym.TouchApp,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Touch Lab", style = label(13.sp, 700), color = cs.onSurface)
                Text(
                    stringResource(R.string.touch_lab_summary),
                    style = label(11.sp),
                    color = cs.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Sym.KeyboardArrowRight,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
    val rates = touch.reportRates
    if (rates.isEmpty()) return
    if (pkg == null) {
        Block(padding = 10.dp) {
            SwitchRow(stringResource(R.string.game_touch), touch.defaultsEnabled, { touch.defaultsEnabled = it })
            Text(stringResource(R.string.game_touch_scope), style = label(12.sp), color = cs.onSurfaceVariant)
        }
        if (!touch.defaultsEnabled) return
    }

    val fallback = stringResource(if (pkg == null) R.string.touch_auto else R.string.touch_default)
    Block(padding = 10.dp) {
        SettingRow(
            stringResource(R.string.touch_report_rate),
            value = if (selected.reportHz == null) effective.reportHz?.let { "$it Hz" } else null,
        )
        Segmented(
            listOf(fallback to null) + rates.map { "$it Hz" to it },
            selected = selected.reportHz,
            onSelect = { touch.setReportHz(pkg, it) },
        )
    }
    Block(padding = 10.dp) {
        val levels = listOf(
            fallback to null,
            stringResource(R.string.touch_off) to 0, stringResource(R.string.touch_low) to 1,
            stringResource(R.string.touch_mid) to 2, stringResource(R.string.touch_high) to 3,
        )
        val (active, help) = effective.edge?.let { rememberPreviewHelp(TunerPreviewSpec(it)) } ?: (false to null)
        SettingRow(
            stringResource(R.string.touch_edge),
            value = if (selected.edge == null) effective.edge?.let { levels[it + 1].first } else null,
            helpActive = active, onHelp = help,
        )
        Segmented(levels, selected.edge, {
            if (active && it == null && defaults.edge == null) help?.invoke()
            touch.setEdgeFilter(pkg, it)
        })
    }
    Block(padding = 10.dp) {
        val fast = stringResource(R.string.touch_fast)
        val stable = stringResource(R.string.touch_stable)
        val manual = if (selected.manual) stringResource(R.string.touch_manual) else fallback
        val inherited = effective.stable.takeIf { selected.stable == null }
        SettingRow(
            stringResource(R.string.touch_response),
            value = inherited?.let { if (it) stable else fast },
        )
        Segmented(
            listOf(manual to null, fast to false, stable to true),
            selected = selected.stable,
            onSelect = { touch.setStable(pkg, it) },
        )
        if (selected.stable == null) {
            if (inherited != null) Text(
                stringResource(R.string.touch_manual_hint), style = label(12.sp), color = cs.onSurfaceVariant,
            )
            TouchTuneSlider(stringResource(R.string.touch_tolerance), selected.tolerance, effective.tolerance, fallback) {
                touch.setTolerance(pkg, it)
            }
            TouchTuneSlider(stringResource(R.string.touch_aim), selected.aimSensitivity, effective.aimSensitivity, fallback) {
                touch.setAimSensitivity(pkg, it)
            }
        }
        TouchTuneSlider(stringResource(R.string.touch_stability), selected.tapStability, effective.tapStability, fallback) {
            touch.setTapStability(pkg, it)
        }
    }
}

@Composable
private fun TouchTuneSlider(
    title: String,
    local: Int?,
    effective: Int?,
    fallback: String,
    onCommit: (Int?) -> Unit,
) {
    var level by remember(local, effective) { mutableIntStateOf(effective ?: 2) }
    val value = when {
        local != null || level != (effective ?: 2) -> "$level / 4"
        effective != null -> "$fallback · $level"
        else -> fallback
    }
    SettingRow(title, value = value) {
        if (local != null) Text(
            stringResource(R.string.touch_reset),
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { onCommit(null) }.padding(6.dp),
            style = label(12.sp, 600),
            color = MaterialTheme.colorScheme.primary,
        )
    }
    Slider(
        level.toFloat(),
        { level = it.roundToInt() },
        range = 0f..4f,
        steps = 3,
        onCommit = { onCommit(it.roundToInt()) },
        description = title,
    )
}

/** Measure MotionEvent delivery while the user draws on the pad. */
@Composable
private fun TouchPad(
    targetHz: Int,
    onPadTouching: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    var touching by remember { mutableStateOf(false) }
    var hz by remember { mutableIntStateOf(0) }
    var peak by remember { mutableIntStateOf(0) }
    var meanDeltaMs by remember { mutableFloatStateOf(0f) }
    var jitterMs by remember { mutableFloatStateOf(0f) }
    var maxSpikeMs by remember { mutableFloatStateOf(0f) }
    var fingerCount by remember { mutableIntStateOf(0) }
    var hasTelemetry by remember { mutableStateOf(false) }

    val targetLabel = if (targetHz == 0) stringResource(R.string.touch_system)
        else stringResource(R.string.touch_requested, targetHz)
    val accentArgb = cs.primary.toArgb()
    val gridArgb = cs.outlineVariant.copy(alpha = 0.24f).toArgb()
    val progress = if (targetHz > 0) (hz.toFloat() / targetHz.toFloat()).coerceIn(0f, 1f) else 0f
    val borderColor = if (touching) cs.primary.copy(alpha = 0.72f) else cs.outlineVariant.copy(alpha = 0.42f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(164.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainerLowest)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp)),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TouchPadSurfaceView(ctx).apply {
                    setColors(accentArgb, gridArgb)
                    onTouchStateChanged = { active ->
                        touching = active
                        onPadTouching(active)
                        if (active) haptics.play(HapticToken.ThumbGrab)
                    }
                    onTierReached = { tier ->
                        haptics.play(if (tier >= 3) HapticToken.SuccessCelebration else HapticToken.ChipSelect)
                    }
                    onTelemetry = { curHz, curPeak, meanMs, jitMs, spkMs, fingers, valid ->
                        hz = curHz
                        peak = curPeak
                        meanDeltaMs = meanMs
                        jitterMs = jitMs
                        maxSpikeMs = spkMs
                        fingerCount = fingers
                        hasTelemetry = valid
                    }
                }
            },
            update = { view ->
                view.setColors(accentArgb, gridArgb)
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(cs.surfaceContainerHigh.copy(alpha = 0.78f))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(cs.primary),
                )
                Text(
                    targetLabel,
                    style = num(10.sp, 650),
                    color = cs.onSurface,
                )
            }
            Text(
                if (fingerCount > 0) "${fingerCount}PT LIVE" else "SWIPE TO TEST",
                style = num(10.sp, 600),
                color = if (fingerCount > 0) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.75f),
            )
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (hz > 0) "$hz" else "—",
                    style = num(34.sp, 720),
                    color = if (hz > 0 && progress >= 0.85f) cs.primary else cs.onSurface,
                )
                Text(
                    text = "Hz",
                    style = label(12.sp, 600),
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 5.dp),
                )
            }
            if (peak > 0) {
                Text(
                    text = "PEAK $peak Hz",
                    style = num(10.5.sp, 620),
                    color = cs.primary.copy(alpha = 0.9f),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasTelemetry) {
                    Text(
                        "Δt %.2f ms".format(java.util.Locale.ROOT, meanDeltaMs),
                        style = num(10.sp, 550),
                        color = cs.onSurfaceVariant,
                    )
                    Text(
                        "Jitter %.2f ms".format(java.util.Locale.ROOT, jitterMs),
                        style = num(10.sp, 550),
                        color = cs.onSurfaceVariant,
                    )
                    Text(
                        "Spike %.1f ms".format(java.util.Locale.ROOT, maxSpikeMs),
                        style = num(10.sp, 550),
                        color = cs.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "Drag or circle freely — scroll locked while touching",
                        style = label(10.5.sp),
                        color = cs.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(cs.surfaceContainerHighest.copy(alpha = 0.5f)),
            ) {
                if (progress > 0f) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .background(cs.primary),
                    )
                }
            }
        }
    }
}

private class TouchPadSurfaceView(context: Context) : View(context) {
    private val meter = RateMeter()
    private val density = resources.displayMetrics.density

    private val trailX = FloatArray(TRAIL_CAP)
    private val trailY = FloatArray(TRAIL_CAP)
    private val trailT = LongArray(TRAIL_CAP)
    private var trailHead = 0
    private var trailCount = 0
    private var lastTrailX = Float.NaN
    private var lastTrailY = Float.NaN

    private val pointerX = FloatArray(MAX_POINTERS)
    private val pointerY = FloatArray(MAX_POINTERS)
    private var activePointers = 0
    private var primaryPointerId = MotionEvent.INVALID_POINTER_ID
    private var highestTier = 0
    private var lastUiEmitMs = 0L

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private var accentColor = 0xFF6750A4.toInt()

    var onTouchStateChanged: ((Boolean) -> Unit)? = null
    var onTierReached: ((Int) -> Unit)? = null
    var onTelemetry: ((hz: Int, peak: Int, meanDeltaMs: Float, jitterMs: Float, maxSpikeMs: Float, fingers: Int, hasTelemetry: Boolean) -> Unit)? = null

    fun setColors(accent: Int, grid: Int) {
        if (accentColor != accent || gridPaint.color != grid) {
            accentColor = accent
            gridPaint.color = grid
            invalidate()
        }
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val nowMs = SystemClock.uptimeMillis()
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                onTouchStateChanged?.invoke(true)
                primaryPointerId = ev.getPointerId(ev.actionIndex)
                highestTier = 0
                meter.reset()
                val nowNs = ev.eventTimeNanos
                meter.addSampleNanos(nowNs)
                meter.addDispatchNanos(nowNs)
                meter.updateNanos(nowNs)
                trailHead = 0
                trailCount = 0
                lastTrailX = Float.NaN
                lastTrailY = Float.NaN
                val x = ev.getX(ev.actionIndex)
                val y = ev.getY(ev.actionIndex)
                pushTrail(x, y, nowMs)
                snapshotPointers(ev, -1)
                emitTelemetry(force = true, nowMs = nowMs)
                invalidate()
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                snapshotPointers(ev, -1)
                emitTelemetry(force = true, nowMs = nowMs)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                snapshotPointers(ev, -1)
                val primaryIdx = if (primaryPointerId != MotionEvent.INVALID_POINTER_ID) {
                    ev.findPointerIndex(primaryPointerId)
                } else {
                    -1
                }
                if (primaryIdx >= 0) {
                    val hist = ev.historySize
                    for (h in 0 until hist) {
                        meter.addSampleNanos(ev.getHistoricalEventTimeNanos(h))
                        pushTrail(ev.getHistoricalX(primaryIdx, h), ev.getHistoricalY(primaryIdx, h), nowMs)
                    }
                    val nowNs = ev.eventTimeNanos
                    meter.addSampleNanos(nowNs)
                    meter.addDispatchNanos(nowNs)
                    meter.updateNanos(nowNs)
                    pushTrail(ev.getX(primaryIdx), ev.getY(primaryIdx), nowMs)

                    val curHz = meter.instantHz
                    val tier = when {
                        curHz >= 460 -> 3
                        curHz >= 230 -> 2
                        curHz >= 115 -> 1
                        else -> 0
                    }
                    if (tier > highestTier) {
                        highestTier = tier
                        onTierReached?.invoke(tier)
                    }
                    emitTelemetry(force = false, nowMs = nowMs)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val upIdx = ev.actionIndex
                if (ev.getPointerId(upIdx) == primaryPointerId) {
                    primaryPointerId = MotionEvent.INVALID_POINTER_ID
                    meter.stop()
                }
                snapshotPointers(ev, upIdx)
                emitTelemetry(force = true, nowMs = nowMs)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                primaryPointerId = MotionEvent.INVALID_POINTER_ID
                activePointers = 0
                meter.stop()
                emitTelemetry(force = true, nowMs = nowMs)
                parent?.requestDisallowInterceptTouchEvent(false)
                onTouchStateChanged?.invoke(false)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun snapshotPointers(ev: MotionEvent, skipIdx: Int) {
        var n = 0
        val count = ev.pointerCount
        for (i in 0 until count) {
            if (i == skipIdx) continue
            if (n >= MAX_POINTERS) break
            pointerX[n] = ev.getX(i)
            pointerY[n] = ev.getY(i)
            n++
        }
        activePointers = n
    }

    private fun pushTrail(x: Float, y: Float, nowMs: Long) {
        if (!lastTrailX.isNaN()) {
            val dx = x - lastTrailX
            val dy = y - lastTrailY
            val minStep = 3.5f * density
            if (dx * dx + dy * dy < minStep * minStep) return
        }
        trailX[trailHead] = x
        trailY[trailHead] = y
        trailT[trailHead] = nowMs
        trailHead = (trailHead + 1) % TRAIL_CAP
        if (trailCount < TRAIL_CAP) trailCount++
        lastTrailX = x
        lastTrailY = y
    }

    private fun emitTelemetry(force: Boolean, nowMs: Long) {
        if (!force && nowMs - lastUiEmitMs < UI_THROTTLE_MS) return
        lastUiEmitMs = nowMs
        onTelemetry?.invoke(
            meter.instantHz,
            meter.peakHz,
            meter.meanDeltaMs,
            meter.jitterMs,
            meter.maxSpikeMs,
            activePointers,
            meter.sampleCount > 1,
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val step = 28f * density
        var x = step
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, gridPaint)
            x += step
        }
        var y = step
        while (y < h) {
            canvas.drawLine(0f, y, w, y, gridPaint)
            y += step
        }

        val nowMs = SystemClock.uptimeMillis()
        var hasAliveTrail = false
        if (trailCount >= 2) {
            val startIdx = (trailHead - trailCount + TRAIL_CAP) % TRAIL_CAP
            var prevIdx = startIdx
            for (i in 1 until trailCount) {
                val curIdx = (startIdx + i) % TRAIL_CAP
                val age = nowMs - trailT[curIdx]
                if (age in 0..TRAIL_TTL_MS) {
                    val ageFade = 1f - age.toFloat() / TRAIL_TTL_MS.toFloat()
                    val posFade = i.toFloat() / trailCount.toFloat()
                    val alpha = (ageFade * posFade).coerceIn(0f, 1f)
                    if (alpha > 0.02f) {
                        hasAliveTrail = true
                        glowPaint.color = withAlpha(accentColor, (alpha * 78f).toInt())
                        glowPaint.strokeWidth = (4f + 7f * posFade) * density
                        canvas.drawLine(trailX[prevIdx], trailY[prevIdx], trailX[curIdx], trailY[curIdx], glowPaint)

                        corePaint.color = withAlpha(accentColor, (alpha * 225f).toInt())
                        corePaint.strokeWidth = (1.5f + 2.5f * posFade) * density
                        canvas.drawLine(trailX[prevIdx], trailY[prevIdx], trailX[curIdx], trailY[curIdx], corePaint)
                    }
                }
                prevIdx = curIdx
            }
        }

        for (i in 0 until activePointers) {
            val px = pointerX[i]
            val py = pointerY[i]
            dotPaint.color = withAlpha(accentColor, 46)
            canvas.drawCircle(px, py, 24f * density, dotPaint)
            ringPaint.color = withAlpha(accentColor, 190)
            canvas.drawCircle(px, py, 16f * density, ringPaint)
            dotPaint.color = withAlpha(accentColor, 245)
            canvas.drawCircle(px, py, 4f * density, dotPaint)
        }

        if (hasAliveTrail && activePointers == 0) {
            postInvalidateOnAnimation()
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    companion object {
        private const val TRAIL_CAP = 64
        private const val MAX_POINTERS = 10
        private const val TRAIL_TTL_MS = 280L
        private const val UI_THROTTLE_MS = 32L
    }
}

// ── sound ─────────────────────────────────────────────────────────────────

@Composable
fun SoundEditor() {
    val dolby = rememberTuning().dolby()
    if (dolby.isAvailable) {
        Block(Modifier.clickable(onClick = dolby::open)) {
            SettingRow("Dolby Atmos", value = "Settings") {
                Icon(Sym.KeyboardArrowRight, contentDescription = null)
            }
        }
    } else {
        Text("Dolby Atmos is unavailable on this device.", style = label(12.sp))
    }
}
