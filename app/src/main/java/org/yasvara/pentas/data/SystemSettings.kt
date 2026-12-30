/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** The few platform settings Pentas reads or writes. The app lists live in [AppLists]. */
@Singleton
class SystemSettings @Inject constructor(@ApplicationContext context: Context) {
    private val resolver = context.contentResolver

    var autoBrightness: Boolean
        get() = Settings.System.getIntForUser(
            resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC, UserHandle.myUserId(),
        ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        set(auto) {
            Settings.System.putIntForUser(
                resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (auto) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                UserHandle.myUserId(),
            )
        }

    /** Three-finger screenshot gesture, 0 when off. */
    var threeScreenshot: Int
        get() = Settings.System.getIntForUser(resolver, KEY_THREE_SCREENSHOT, 0, UserHandle.myUserId())
        set(value) { Settings.System.putIntForUser(resolver, KEY_THREE_SCREENSHOT, value, UserHandle.myUserId()) }

    private companion object {
        const val KEY_THREE_SCREENSHOT = "three_finger_gesture"
    }
}
