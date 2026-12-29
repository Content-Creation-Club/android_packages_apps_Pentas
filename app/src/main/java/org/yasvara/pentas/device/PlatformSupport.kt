/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.device

import android.content.Context
import android.os.ServiceManager
import org.yasvara.pentas.overlay.dock.freeformAvailable

object PlatformSupport {
    val pentasService: Boolean by lazy { runCatching { ServiceManager.checkService("yasvara_pentas") != null }.getOrDefault(false) }

    /** LMOFreeform, which opens apps in floating windows on PenguinOS. */
    fun freeform(context: Context): Boolean = freeformAvailable(context)
}
