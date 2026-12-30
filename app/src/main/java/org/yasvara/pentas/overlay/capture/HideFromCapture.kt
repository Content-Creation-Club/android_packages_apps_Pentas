/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay.capture

import android.util.Log
import android.view.SurfaceControl
import android.view.ViewRootImpl
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

@Composable
fun HideFromCapture(hide: Boolean = true) {
    val view = LocalView.current
    DisposableEffect(view, hide) {
        val root: ViewRootImpl? = view.viewRootImpl
        val callback = object : ViewRootImpl.SurfaceChangedCallback {
            override fun surfaceCreated(t: SurfaceControl.Transaction) {
                root?.surfaceControl?.let { t.setSkipScreenshot(it, hide) }
            }

            override fun surfaceReplaced(t: SurfaceControl.Transaction) {
                root?.surfaceControl?.let { t.setSkipScreenshot(it, hide) }
            }

            override fun surfaceDestroyed() = Unit
        }
        root?.addSurfaceChangedCallback(callback)
        root?.surfaceControl?.takeIf { it.isValid }?.let { sc ->
            runCatching { SurfaceControl.Transaction().use { it.setSkipScreenshot(sc, hide).apply() } }
                .onFailure { Log.w("Pentas", "Couldn't set capture visibility", it) }
        }
        onDispose { root?.removeSurfaceChangedCallback(callback) }
    }
}
