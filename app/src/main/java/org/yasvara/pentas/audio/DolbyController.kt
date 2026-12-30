/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.audio

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Lunaris owns the device's profile IDs, per-app choices and audio effect. */
@Singleton
class DolbyController @Inject constructor(@ApplicationContext private val context: Context) {
    private val panel = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
        .setPackage("org.lunaris.dolby")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    val isAvailable: Boolean get() = panel.resolveActivity(context.packageManager) != null

    fun open() = context.startActivity(panel)
}
