/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.yasvara.pentas.R
import org.yasvara.pentas.data.GameModes
import org.yasvara.pentas.overlay.theme.openGameSettings
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.overlay.Page
import org.yasvara.pentas.overlay.tiles.TileAction
import org.yasvara.pentas.overlay.tiles.tilePainter
import org.yasvara.pentas.session.SidebarMode
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.RoundButton
import org.yasvara.pentas.ui.kit.Slider
import org.yasvara.pentas.ui.kit.floatingReorderItem
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.ui.kit.rememberLinearReorderState
import org.yasvara.pentas.ui.kit.segmentShape
import kotlin.math.abs
import kotlin.math.roundToInt

/** GPU-only tactile press-scale feedback without changing layout bounds or triggering relayout. */
@Composable
internal fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.95f,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = Kit.fast(),
        label = "pressScale",
    )
    return this.graphicsLayer {
        val s = scaleState.value
        scaleX = s
        scaleY = s
    }
}

@Composable
fun Home(mode: Int) {
    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(Kit.Gap)) {
        Header()
        if (mode == SidebarMode.MODE_GAME) Monitor(Modifier.weight(1f)) { Controls() } else VideoControls()
    }
}

private val modeOptions = GameModes.ALL.map { GameModes.nameOf(it) to it }

@Composable
internal fun GameModeSelector() {
    val overlay = LocalOverlay.current
    Segmented(modeOptions, selected = overlay.state.gameMode.intValue, onSelect = overlay::selectGameMode)
}

/** Everything under the live tiles. */
@Composable
private fun ColumnScope.Controls() {
    GameModeSelector()
    MediaCard()
    BrightnessRow()
    Toggles()
    Spacer(Modifier.weight(1f))
    Tools()
}

@Composable
private fun ColumnScope.VideoControls() {
    MediaCard()
    BrightnessRow()
    Toggles()
    Spacer(Modifier.weight(1f))
    Tools { it.id != "lock_gesture" && it.id != "stats_record" }
}

@Composable
fun rememberClock(): String {
    val ctx = LocalContext.current
    val fmt = remember(ctx) { DateFormat.getTimeFormat(ctx) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(60_000 - now % 60_000) }
    }
    return remember(now, fmt) { fmt.format(now) }
}

private data class HeaderBatterySlice(
    val capacity: Int,
    val charging: Boolean,
    val powerTenths: Int,
    val tempInt: Int,
    val hot: Boolean,
)

@Composable
private fun Header() {
    val o = LocalOverlay.current
    Row(
        Modifier.fillMaxWidth().height(32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Clock and battery take what the buttons leave; the chip ellipsizes before a button goes.
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HeaderClock()
            HeaderBatteryPill(Modifier.weight(1f, fill = false))
        }
        RoundButton(R.drawable.sym_tune, "Tuner", { o.state.tuner(o.state.tunerTab.value) })
        RoundButton(R.drawable.sym_edit, "Edit", { o.state.open(Page.EDIT) })
        GameSettingsButton()
    }
}

@Composable
private fun HeaderClock() {
    Text(
        rememberClock(),
        style = num(13.sp, 560).copy(fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun HeaderBatteryPill(modifier: Modifier = Modifier) {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val snapshotState = o.bus.snapshot.collectAsState()
    val slice by remember {
        derivedStateOf {
            val s = snapshotState.value
            val clampedW = if (abs(s.batteryPowerW) < 0.05f) 0.0f else abs(s.batteryPowerW)
            HeaderBatterySlice(
                capacity = s.batteryCapacity,
                charging = s.batteryCharging,
                powerTenths = (clampedW * 10f).roundToInt(),
                tempInt = s.batteryTempC.roundToInt(),
                hot = s.batteryTempC >= 42f,
            )
        }
    }
    val subFg = if (slice.hot) cs.error else cs.onSurfaceVariant

    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .height(24.dp)
            .pressScale(interaction, 0.96f)
            .clip(CircleShape)
            .background(cs.surfaceContainerHigh)
            .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                haptics.play(HapticToken.TapLight)
                o.state.open(Page.BATTERY)
            }.padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        BatteryGlyph(
            level = slice.capacity,
            charging = slice.charging,
        )
        Text(
            "${slice.capacity}%",
            style = num(11.sp, 600).copy(fontFeatureSettings = "tnum"),
            color = cs.onSurface,
            maxLines = 1,
        )
        val displayW = slice.powerTenths / 10f
        val prefix = when {
            slice.powerTenths == 0 -> ""
            slice.charging -> "+"
            else -> "−"
        }
        Text(
            "%s%.1fW · %d°".format(prefix, displayW, slice.tempInt),
            style = label(10.sp, 500).copy(fontFeatureSettings = "tnum"),
            color = subFg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BatteryGlyph(
    level: Int,
    charging: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    val fill = when {
        charging -> cs.primary
        level <= 15 -> cs.error
        else -> cs.onSurface
    }
    val outlineColor = cs.outline
    val trackColor = cs.surfaceContainerHigh

    val clampedFrac = level.coerceIn(0, 100) / 100f

    Box(
        Modifier
            .size(17.5.dp, 10.dp)
            .drawWithCache {
                val bodyW = 16.dp.toPx()
                val bodyH = 10.dp.toPx()
                val pad = 1.5.dp.toPx()
                val innerW = bodyW - pad * 2f
                val innerH = bodyH - pad * 2f
                val outerCr = CornerRadius(3.dp.toPx())
                val innerCr = CornerRadius(2.dp.toPx())
                val nubW = 1.5.dp.toPx()
                val nubH = 4.dp.toPx()

                val innerClip = Path().apply {
                    addRoundRect(
                        androidx.compose.ui.geometry.RoundRect(
                            left = pad,
                            top = pad,
                            right = pad + innerW,
                            bottom = pad + innerH,
                            cornerRadius = innerCr,
                        )
                    )
                }

                // Unified lightning bolt centered inside the 16x10 dp battery body.
                val boltPath = Path().apply {
                    moveTo(bodyW * 0.56f, bodyH * 0.12f)
                    lineTo(bodyW * 0.34f, bodyH * 0.54f)
                    lineTo(bodyW * 0.50f, bodyH * 0.54f)
                    lineTo(bodyW * 0.44f, bodyH * 0.88f)
                    lineTo(bodyW * 0.66f, bodyH * 0.46f)
                    lineTo(bodyW * 0.50f, bodyH * 0.46f)
                    close()
                }

                onDrawBehind {
                    // 1. Battery shell & positive terminal nub
                    drawRoundRect(
                        color = outlineColor,
                        size = Size(bodyW, bodyH),
                        cornerRadius = outerCr,
                    )
                    drawRect(
                        color = outlineColor,
                        topLeft = Offset(bodyW, (bodyH - nubH) * 0.5f),
                        size = Size(nubW, nubH),
                    )
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(pad, pad),
                        size = Size(innerW, innerH),
                        cornerRadius = innerCr,
                    )

                    clipPath(innerClip) {
                        drawRect(color = fill, topLeft = Offset(pad, pad), size = Size(innerW * clampedFrac, innerH))
                    }
                    if (charging) {
                        drawPath(path = boltPath, color = if (level >= 50) cs.onPrimary else cs.primary)
                    }
                }
            },
    )
}

// ── media ─────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MediaCard() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val np by o.media.now
    val cookie = MaterialShapes.Cookie9Sided.toShape()
    AnimatedVisibility(
        visible = np != null,
        enter = expandVertically(Kit.default()) + fadeIn(Kit.fast()),
        exit = shrinkVertically(Kit.default()) + fadeOut(Kit.fast()),
    ) {
        val n = np ?: return@AnimatedVisibility
        val artBitmap = remember(n.art) { n.art?.asImageBitmap() }
        val subtitle = remember(n.artist, n.app) {
            listOf(n.artist, n.app).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        Row(
            Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainer)
                .padding(start = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(40.dp).clip(cookie).background(cs.tertiaryContainer), contentAlignment = Alignment.Center) {
                artBitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    ?: Glyph(R.drawable.sym_music_note, cs.onTertiaryContainer, 18.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(n.title, style = label(12.5.sp, 600), color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    subtitle,
                    style = label(10.5.sp), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (n.durationMs > 0) {
                    MediaProgressBar(
                        playing = n.playing,
                        durationMs = n.durationMs,
                        positionAt = n::position,
                    )
                }
            }
            RoundButton(R.drawable.sym_skip_previous, "Previous", o.media::previous, size = 28.dp)
            MediaPlay(n.playing, o.media::playPause)
            RoundButton(R.drawable.sym_skip_next, "Next", o.media::next, size = 28.dp)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MediaProgressBar(
    playing: Boolean,
    durationMs: Long,
    positionAt: (Long) -> Long,
) {
    val cs = MaterialTheme.colorScheme
    var t by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(playing) {
        while (playing) {
            t = android.os.SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    val p = (positionAt(t).toFloat() / durationMs).coerceIn(0f, 1f)
    LinearWavyProgressIndicator(
        progress = { p },
        modifier = Modifier.fillMaxWidth().height(8.dp),
        color = cs.primary,
        trackColor = cs.outlineVariant,
        amplitude = { if (playing) 1f else 0f },
    )
}

@Composable
private fun MediaPlay(playing: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val interaction = remember { MutableInteractionSource() }
    val r by animateDpAsState(if (playing) 12.dp else 20.dp, Kit.fast(), label = "play")
    Box(
        Modifier
            .size(40.dp)
            .pressScale(interaction, 0.92f)
            .clip(RoundedCornerShape(r))
            .background(cs.primary)
            .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                haptics.play(if (!playing) HapticToken.SwitchOn else HapticToken.SwitchOff)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) { Glyph(if (playing) R.drawable.sym_pause else R.drawable.sym_play_arrow, cs.onPrimary, 20.dp) }
}

// ── brightness, toggles, tools ────────────────────────────────────────────

@Composable
private fun BrightnessRow() {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val level by o.brightness.level
    val auto by o.brightness.auto
    val autoBg by animateColorAsState(if (auto) cs.primary else cs.surfaceContainerHigh, label = "autoBrightBg")
    val autoRadius by animateDpAsState(if (auto) 16.dp else 10.dp, Kit.fast(), label = "autoBrightR")
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Slider(
            level,
            o.brightness::set,
            Modifier.weight(1f),
            height = 32.dp,
            icon = R.drawable.sym_brightness_7,
        )
        Box(
            Modifier
                .size(32.dp)
                .pressScale(interaction, 0.92f)
                .clip(RoundedCornerShape(autoRadius))
                .background(autoBg)
                .clickable(
                    interactionSource = interaction,
                    indication = LocalIndication.current,
                    role = Role.Switch,
                ) {
                    val nextAuto = !auto
                    o.brightness.toggleAuto()
                    haptics.play(if (nextAuto) HapticToken.SwitchOn else HapticToken.SwitchOff)
                }
                .semantics { contentDescription = if (auto) "Auto brightness on" else "Auto brightness off" },
            contentAlignment = Alignment.Center,
        ) {
            Glyph(
                R.drawable.sym_brightness_auto,
                tint = if (auto) cs.onPrimary else cs.onSurfaceVariant,
                size = 17.dp,
            )
        }
    }
}

@Composable
private fun Toggles() {
    val o = LocalOverlay.current
    val haptics = LocalPentasHaptics.current
    val tiles = o.tiles.toggles
    val ids = remember(tiles) { tiles.map { it.id } }
    val reorder = rememberLinearReorderState(horizontal = true, gap = 2.dp)
    Row(Modifier.fillMaxWidth().height(38.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        tiles.forEachIndexed { i, t ->
            key(t.id) {
                val floating = reorder.draggingId == t.id && reorder.lifted
                ToggleTile(
                    t = t,
                    index = i,
                    total = tiles.size,
                    floating = floating,
                    applyReorder = { shape ->
                        floatingReorderItem(
                            state = reorder,
                            id = t.id,
                            ids = ids,
                            shape = shape,
                            onSwap = { from, to -> o.tiles.moveToggle(from, to) },
                            onCommit = { o.tiles.persistOrder() },
                            onLongTap = {
                                haptics.play(HapticToken.ThumbGrab)
                                t.onLongClick()
                            },
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun RowScope.ToggleTile(
    t: TileAction,
    index: Int,
    total: Int,
    floating: Boolean,
    applyReorder: @Composable Modifier.(androidx.compose.ui.graphics.Shape) -> Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val on by t.observeEnabled()
    val shape = segmentShape(index, total, on, 19.dp)
    val bg by animateColorAsState(if (on) cs.primary else cs.surfaceContainerHigh, label = "tgbg")
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .pressScale(interaction, 0.94f)
            .applyReorder(shape)
            .clip(shape)
            .background(bg)
            .then(if (floating) Modifier.border(1.5.dp, cs.onPrimary.copy(alpha = 0.6f), shape) else Modifier)
            .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                haptics.play(
                    when {
                        t.id == "screenshot" -> HapticToken.SuccessCelebration
                        !on -> HapticToken.SwitchOn
                        else -> HapticToken.SwitchOff
                    }
                )
                t.toggle()
            },
        contentAlignment = Alignment.Center,
    ) { TileIcon(t, if (on) cs.onPrimary else cs.onSurface) }
}

@Composable
private fun TileIcon(t: TileAction, tint: Color) {
    Icon(tilePainter(t), t.label, Modifier.size(19.dp), tint = tint)
}

@Composable
private fun Tools(shown: (TileAction) -> Boolean = { true }) {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val scope = rememberCoroutineScope()
    val tools = o.tiles.tools.filter(shown)
    val pages = remember(tools) { tools.chunked(4) }
    if (pages.isEmpty()) return
    val pager = rememberPagerState { pages.size }
    val reorder = rememberLinearReorderState(horizontal = true, gap = 4.dp)
    val tileShape = remember { RoundedCornerShape(12.dp) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth(),
            pageSpacing = 8.dp,
            userScrollEnabled = !reorder.isDragging,
        ) { p ->
            val pageItems = pages.getOrNull(p).orEmpty()
            val pageIds = remember(pageItems) { pageItems.map { it.id } }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                pageItems.forEach { t ->
                    key(t.id) {
                        val floating = reorder.draggingId == t.id && reorder.lifted
                        ToolTile(
                            t = t,
                            shape = tileShape,
                            floating = floating,
                            reorderModifier = Modifier.floatingReorderItem(
                                state = reorder,
                                id = t.id,
                                ids = pageIds,
                                shape = tileShape,
                                onSwap = { from, to ->
                                    val fromId = pageIds.getOrNull(from) ?: return@floatingReorderItem
                                    val toId = pageIds.getOrNull(to) ?: return@floatingReorderItem
                                    o.tiles.moveTool(fromId, toId)
                                },
                                onCommit = { o.tiles.persistOrder() },
                                onLongTap = {
                                    haptics.play(HapticToken.ThumbGrab)
                                    t.onLongClick()
                                },
                                onEdgeHover = { dir ->
                                    val targetPage = (p + dir).coerceIn(0, pages.lastIndex)
                                    if (targetPage != p) {
                                        val neighbor = if (dir > 0) pages[targetPage].firstOrNull() else pages[targetPage].lastOrNull()
                                        if (neighbor != null) {
                                            o.tiles.moveTool(t.id, neighbor.id)
                                            scope.launch { pager.animateScrollToPage(targetPage) }
                                        }
                                    }
                                },
                            ),
                        )
                    }
                }
                repeat(4 - pageItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (pages.size > 1) Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(pages.size) { i ->
                val selected = i == pager.currentPage
                val dotColor by animateColorAsState(if (selected) cs.primary else cs.outlineVariant, label = "dotColor")
                val dotScale = animateFloatAsState(if (selected) 1f else 0.4f, Kit.fast(), label = "dotScale")
                Box(
                    Modifier
                        .size(width = 10.dp, height = 4.dp)
                        .graphicsLayer { scaleX = dotScale.value }
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
        }
    }
}

@Composable
private fun RowScope.ToolTile(
    t: TileAction,
    shape: androidx.compose.ui.graphics.Shape,
    floating: Boolean,
    reorderModifier: Modifier,
) {
    val o = LocalOverlay.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalPentasHaptics.current
    val on by t.observeEnabled()
    val widgets = t.id == "widgets"
    val count = if (widgets) o.widgets.settings.count else 0
    val active = on || (widgets && count > 0)
    val bg by animateColorAsState(if (active) cs.secondaryContainer else cs.surfaceContainer, label = "toolBg")
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .weight(1f)
            .height(40.dp)
            .pressScale(interaction, 0.94f)
            .then(reorderModifier)
            .clip(shape)
            .background(bg)
            .then(if (floating) Modifier.border(1.5.dp, cs.primary.copy(alpha = 0.7f), shape) else Modifier)
            .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                haptics.play(
                    when {
                        t.id == "screenshot" -> HapticToken.SuccessCelebration
                        !active -> HapticToken.SwitchOn
                        else -> HapticToken.SwitchOff
                    }
                )
                t.toggle()
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        TileIcon(t, if (active) cs.onSecondaryContainer else cs.onSurface)
        Text(
            if (widgets && count > 0) "${t.label} · $count" else t.label,
            style = label(10.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (active) cs.onSecondaryContainer else cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun GameSettingsButton() {
    val o = LocalOverlay.current
    val context = LocalContext.current
    val quickTheme = o.session.isGame && o.settings.quickThemeSwitcherState.value
    RoundButton(
        R.drawable.sym_settings, "App settings", { openGameSettings(o, context) },
        onLongClick = if (quickTheme) ({ o.state.themePickerOpen.value = !o.state.themePickerOpen.value }) else null,
    )
}
