/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.tuning

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import org.yasvara.pentas.audio.DolbyController
import org.yasvara.pentas.data.AngleDriver
import org.yasvara.pentas.data.PerAppSettingStore
import org.yasvara.pentas.data.settings.TouchSettingsStore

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
