/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import org.yasvara.pentas.R
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.Kit
import org.yasvara.pentas.ui.kit.ListItem
import org.yasvara.pentas.ui.kit.Section
import org.yasvara.pentas.ui.kit.Toggle
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.kit.num

private fun tnum(size: TextUnit, weight: Int = 600) =
    num(size, weight).copy(fontFeatureSettings = "tnum")

private data class BtDeviceRow(
    val device: BluetoothDevice,
    val title: String,
    val connected: Boolean,
    val battery: Int,
)

private data class WifiScanRow(
    val ssid: String,
    val networkId: Int?,
    val bars: Int,
)

/** Re-runs [onEvent] whenever one of [actions] is broadcast, while composed. */
@Composable
private fun Broadcasts(vararg actions: String, onEvent: (Intent) -> Unit) {
    val ctx = LocalContext.current
    val currentOnEvent by rememberUpdatedState(onEvent)
    DisposableEffect(ctx) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = currentOnEvent(i)
        }
        ctx.registerReceiver(r, IntentFilter().apply { actions.forEach(::addAction) }, Context.RECEIVER_EXPORTED)
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
}

@Composable
private fun MetricRow(
    title: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            style = label(12.5.sp),
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        Text(
            value,
            style = tnum(12.sp, 500),
            color = valueColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyStateCard(icon: Int, title: String, subtitle: String) {
    val cs = MaterialTheme.colorScheme
    Block(padding = 12.dp) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(cs.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(icon, cs.onSurfaceVariant, 16.dp)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = label(13.sp, 600), color = cs.onSurface, maxLines = 1)
                Text(subtitle, style = label(11.sp), color = cs.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun BluetoothPage() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val adapter = remember(ctx) { ctx.getSystemService(BluetoothManager::class.java)?.adapter }
    var on by remember { mutableStateOf(adapter?.isEnabled == true) }
    var devices by remember { mutableStateOf(emptyList<BtDeviceRow>()) }
    val sync = remember(adapter) {
        {
            on = adapter?.isEnabled == true
            devices = runCatching { adapter?.bondedDevices?.toList() }.getOrNull().orEmpty()
                .map { d ->
                    BtDeviceRow(
                        device = d,
                        title = d.alias ?: d.name ?: d.address,
                        connected = d.isConnected,
                        battery = d.batteryLevel,
                    )
                }
                .sortedWith(compareByDescending<BtDeviceRow> { it.connected }.thenBy { it.title })
        }
    }
    LaunchedEffect(sync) { sync() }
    Broadcasts(
        BluetoothAdapter.ACTION_STATE_CHANGED, BluetoothDevice.ACTION_ACL_CONNECTED,
        BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothDevice.ACTION_BOND_STATE_CHANGED,
        BluetoothDevice.ACTION_BATTERY_LEVEL_CHANGED,
    ) { sync() }
    SubPage("Bluetooth", trailing = {
        Toggle(on, { want -> runCatching { if (want) adapter?.enable() else adapter?.disable() } })
    }) {
        if (!on) {
            EmptyStateCard(R.drawable.sym_bluetooth, "Bluetooth is off", "Turn on to manage paired devices")
            return@SubPage
        }
        if (devices.isEmpty()) {
            EmptyStateCard(R.drawable.sym_bluetooth, "No paired devices", "Pair a device in system Settings first")
            return@SubPage
        }
        Section("Paired devices")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            devices.forEachIndexed { i, row ->
                ListItem(
                    title = row.title,
                    shape = Kit.connected(i, devices.size),
                    subtitle = if (row.connected) "Connected" else null,
                    selected = row.connected,
                    leading = {
                        Glyph(
                            R.drawable.sym_bluetooth,
                            if (row.connected) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            18.dp,
                        )
                    },
                    trailing = if (row.connected && row.battery in 0..100) ({
                        Text(
                            "${row.battery}%",
                            style = tnum(11.sp, 600),
                            color = cs.onSecondaryContainer,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }) else null,
                    onClick = { runCatching { if (row.connected) row.device.disconnect() else row.device.connect() } },
                )
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun WifiPage() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val wifi = remember(ctx) { ctx.getSystemService(WifiManager::class.java) }
    var on by remember { mutableStateOf(wifi.isWifiEnabled) }
    var rev by remember { mutableIntStateOf(0) }
    Broadcasts(
        WifiManager.WIFI_STATE_CHANGED_ACTION, WifiManager.SCAN_RESULTS_AVAILABLE_ACTION,
        WifiManager.NETWORK_STATE_CHANGED_ACTION,
    ) { on = wifi.isWifiEnabled; rev++ }
    LaunchedEffect(on) { if (on) runCatching { wifi.startScan() } }
    SubPage("Wi-Fi", trailing = { Toggle(on, { wifi.setWifiEnabled(it) }) }) {
        if (!on) {
            EmptyStateCard(R.drawable.sym_wifi, "Wi-Fi is off", "Turn on to view and join nearby networks")
            return@SubPage
        }
        @Suppress("DEPRECATION") val info = remember(rev) { wifi.connectionInfo }
        val current = info?.ssid?.trim('"')?.takeIf { info.networkId != -1 }
        if (current != null) Block(padding = 10.dp) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Glyph(R.drawable.sym_wifi, cs.primary, 18.dp)
                Text(
                    current,
                    style = label(13.sp, 600),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Connected",
                    style = label(10.sp, 600),
                    color = cs.onSecondaryContainer,
                    modifier = Modifier.clip(CircleShape).background(cs.secondaryContainer)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            MetricRow("Signal", "${info.rssi} dBm")
            MetricRow("Link", "${info.linkSpeed} Mbps · ${String.format(Locale.US, "%.1f", info.frequency / 1000f)} GHz")
        }
        @Suppress("DEPRECATION") val nearby = remember(rev, current) {
            val saved = runCatching { wifi.configuredNetworks }.getOrNull().orEmpty()
                .associateBy { it.SSID.trim('"') }
            wifi.scanResults.filter { it.SSID.isNotEmpty() && it.SSID != current }
                .groupBy { it.SSID }.map { (_, v) -> v.maxBy { it.level } }
                .sortedWith(compareByDescending<android.net.wifi.ScanResult> { it.SSID in saved }.thenByDescending { it.level })
                .map { r ->
                    WifiScanRow(
                        ssid = r.SSID,
                        networkId = saved[r.SSID]?.networkId,
                        bars = WifiManager.calculateSignalLevel(r.level, 5),
                    )
                }
        }
        if (nearby.isNotEmpty()) {
            Section("Nearby")
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                nearby.forEachIndexed { i, r ->
                    val saved = r.networkId != null
                    ListItem(
                        title = r.ssid,
                        shape = Kit.connected(i, nearby.size),
                        subtitle = if (saved) "Saved" else null,
                        leading = {
                            Glyph(
                                R.drawable.sym_wifi,
                                if (saved) cs.onSurface else cs.onSurfaceVariant,
                                18.dp,
                            )
                        },
                        trailing = {
                            Text(
                                "${r.bars}/4",
                                style = tnum(11.sp, 500),
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        onClick = r.networkId?.let { id -> { wifi.connect(id, null) } },
                    )
                }
            }
        }
    }
}
