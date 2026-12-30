/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.dock

import android.app.ActivityTaskManager
import android.app.WindowConfiguration
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

internal const val SHORTCUT_WINDOW_MODE = WindowConfiguration.WINDOWING_MODE_FREEFORM
internal const val SHORTCUT_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK

internal fun canOpenInWindow(context: Context): Boolean =
    ActivityTaskManager.supportsMultiWindow(context) &&
        (context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT) ||
            Settings.Global.getInt(
                context.contentResolver, Settings.Global.DEVELOPMENT_ENABLE_FREEFORM_WINDOWS_SUPPORT, 0,
            ) != 0)
