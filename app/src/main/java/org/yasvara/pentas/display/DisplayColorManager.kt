/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.display

import android.content.Context
import android.hardware.display.ColorDisplayManager
import android.hardware.display.ColorDisplayManager.COLOR_MODE_AUTOMATIC
import android.hardware.display.ColorDisplayManager.COLOR_MODE_BOOSTED
import android.hardware.display.ColorDisplayManager.COLOR_MODE_NATURAL
import android.hardware.display.ColorDisplayManager.COLOR_MODE_SATURATED

/** Only override an explicitly selected, supported mode, and restore it when the session ends. */
class DisplayColorManager(context: Context) {
    private val manager = context.getSystemService(ColorDisplayManager::class.java)
    private val modes = listOf(
        COLOR_MODE_BOOSTED, COLOR_MODE_SATURATED, COLOR_MODE_AUTOMATIC, COLOR_MODE_NATURAL,
    )
    private val available = context.resources.getIntArray(com.android.internal.R.array.config_availableColorModes)
    val styles = listOf("Default" to 0) + listOf("Boosted", "Saturated", "Auto", "Natural")
        .mapIndexedNotNull { index, label ->
            if (modes[index] in available) label to (index + 1) else null
        }

    private var original: Int? = null

    @Synchronized
    fun applyStyle(style: Int) {
        val target = modes.getOrNull(style - 1)?.takeIf { it in available }
        if (target == null) return restore()
        runCatching {
            if (original == null) original = manager.colorMode
            manager.setColorMode(target)
        }
    }

    @Synchronized
    fun restore() {
        val mode = original ?: return
        runCatching { manager.setColorMode(mode) }
        original = null
    }
}
