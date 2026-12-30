/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.yasvara.pentas.overlay.LocalOverlay
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.SettingRow
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num
import org.yasvara.pentas.ui.tuning.GameBypass
import kotlin.math.abs

private fun tnum(size: TextUnit, weight: Int = 600) =
    num(size, weight).copy(fontFeatureSettings = "tnum")

@Composable
fun BatteryPage() {
    val cs = MaterialTheme.colorScheme
    val o = LocalOverlay.current
    val bus = o.bus
    val snapshot by bus.snapshot.collectAsState()
    var flow by remember { mutableStateOf(listOf<Float>()) }
    LaunchedEffect(bus) {
        while (true) {
            val sample = bus.snapshot.value
            val watts = abs(sample.batteryPowerW)
            flow = (flow + if (sample.batteryCharging) watts else -watts).takeLast(90)
            delay(1000)
        }
    }
    SubPage("Battery") {
        val displayW = abs(snapshot.batteryPowerW)
        val sign = when {
            displayW < 0.005f -> ""
            snapshot.batteryCharging -> "+"
            else -> "−"
        }
        Block(padding = 12.dp) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${snapshot.batteryCapacity}%", style = tnum(30.sp, 620), color = if (snapshot.batteryCharging) cs.primary else cs.onSurface)
                Column(Modifier.padding(bottom = 3.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        "%s%.2f W".format(sign, displayW),
                        style = tnum(13.sp, 600),
                        color = cs.onSurface,
                        maxLines = 1,
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(Kit.Gap)) {
                Chip("Battery", "%.1f°".format(snapshot.batteryTempC), snapshot.batteryTempC >= 42f, Modifier.weight(1f))
                Chip("CPU", "%.1f°".format(snapshot.cpuTempC), false, Modifier.weight(1f))
                Chip("GPU", "%.1f°".format(snapshot.gpuTempC), false, Modifier.weight(1f))
            }
        }
        Block(padding = 10.dp) {
            PowerFlow(flow)
            SettingRow("Power", value = if (snapshot.batteryCharging) "Charging" else "On battery")
        }
        o.pkg?.let { GameBypass(o.perApp, it) }
    }
}

@Composable
private fun Chip(name: String, value: String, warn: Boolean, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (warn) cs.errorContainer else cs.surfaceContainerHigh, Kit.fast(), label = "chipBg")
    val fg by animateColorAsState(if (warn) cs.onErrorContainer else cs.onSurface, Kit.fast(), label = "chipFg")
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(value, style = tnum(13.sp, 620), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(name, style = label(10.sp), color = if (warn) fg.copy(alpha = 0.8f) else cs.onSurfaceVariant, maxLines = 1)
    }
}

/** Power into (+) or out of (−) the pack over the last 90 s; the centre line is 0 W. */
@Composable
private fun PowerFlow(history: List<Float>) {
    val cs = MaterialTheme.colorScheme
    val path = remember { Path() }
    Canvas(Modifier.fillMaxWidth().height(64.dp).padding(vertical = 2.dp)) {
        val mid = size.height / 2
        drawLine(cs.outlineVariant, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
        if (history.size < 2) return@Canvas
        val peak = history.maxOf { abs(it) }.coerceAtLeast(0.5f)
        val dx = size.width / (history.size - 1)
        val padY = 3.dp.toPx()
        path.reset()
        history.forEachIndexed { i, v ->
            val y = mid - v / peak * (mid - padY)
            if (i == 0) path.moveTo(0f, y) else path.lineTo(i * dx, y)
        }
        drawPath(
            path,
            if (history.last() >= 0f) cs.primary else cs.tertiary,
            style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
