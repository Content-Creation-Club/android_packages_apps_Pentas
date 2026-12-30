/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.tuning

import android.content.Context
import android.os.UserHandle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import org.yasvara.pentas.audio.DolbyController
import org.yasvara.pentas.data.AngleDriver
import org.yasvara.pentas.data.PerAppSettingStore
import org.yasvara.pentas.data.settings.TouchSettingsStore
import org.yasvara.pentas.ui.kit.Block
import org.yasvara.pentas.ui.kit.SwitchRow
import org.yasvara.pentas.ui.kit.label

/** Shared editors for the per-game page and the sidebar. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TuningDeps {
    fun perApp(): PerAppSettingStore
    fun touch(): TouchSettingsStore
    fun dolby(): DolbyController
    fun angle(): AngleDriver
}

@Composable
fun rememberTuning(): TuningDeps {
    val ctx: Context = LocalContext.current
    return remember(ctx.applicationContext) {
        EntryPointAccessors.fromApplication(ctx.applicationContext, TuningDeps::class.java)
    }
}

@Composable
fun GameBypass(perApp: PerAppSettingStore, pkg: String) {
    if (UserHandle.myUserId() != UserHandle.USER_SYSTEM) return
    val pref = perApp.gameBypass(pkg)
    Block {
        SwitchRow("Auto bypass", pref.state.value, pref::set)
        Text(
            "Request bypass charging while playing this game.",
            style = label(12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
