/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.dock

import android.app.ActivityOptions
import android.content.Context
import android.graphics.Rect
import android.util.Log
import android.view.View
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import kotlin.math.roundToInt

/** Computes display-space screen bounds of a Compose node inside an overlay [view]. */
fun screenBoundsOf(view: View, coords: LayoutCoordinates): Rect? {
    if (!coords.isAttached) return null
    val loc = IntArray(2)
    view.getLocationOnScreen(loc)
    val b = coords.boundsInRoot()
    val l = loc[0] + b.left.roundToInt()
    val t = loc[1] + b.top.roundToInt()
    val r = loc[0] + b.right.roundToInt()
    val bot = loc[1] + b.bottom.roundToInt()
    return if (r > l && bot > t) Rect(l, t, r, bot) else null
}

/** WindowManager owns window placement and resize policy. */
fun Shortcuts.openInWindow(context: Context, pkg: String, sourceBounds: Rect?, onOpened: () -> Unit) {
    val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return
    // A disabled Moment request would otherwise be launched as a normal activity.
    if (!canOpenInWindow(context)) return
    intent.addFlags(SHORTCUT_FLAGS)
    intent.sourceBounds = sourceBounds
    val options = ActivityOptions.makeBasic().apply {
        setLaunchWindowingMode(SHORTCUT_WINDOW_MODE)
    }
    runCatching {
        context.startActivity(intent, options.toBundle())
    }.onSuccess {
        recordLaunch(pkg)
        onOpened()
    }.onFailure { Log.w("Pentas", "Window launch of $pkg failed", it) }
}
