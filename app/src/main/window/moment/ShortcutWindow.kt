// SPDX-License-Identifier: Apache-2.0
package org.yasvara.pentas.overlay.dock

import android.app.WindowConfiguration
import android.content.Context
import android.content.Intent
import android.provider.Settings

internal const val SHORTCUT_WINDOW_MODE = WindowConfiguration.WINDOWING_MODE_MOMENT
internal const val SHORTCUT_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK

internal fun canOpenInWindow(context: Context): Boolean =
    Settings.Secure.getInt(context.contentResolver, Settings.Secure.MOMENT_ENABLED, 0) != 0
