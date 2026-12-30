/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.overlay

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import org.yasvara.pentas.data.GameModes
import org.yasvara.pentas.overlay.ui.monitor.MonitorMetric
import org.yasvara.pentas.ui.tuning.TunerPreviewController
import javax.inject.Inject
import javax.inject.Singleton

/** Where the open panel is. One page at a time; the rail stays. */
enum class Page { HOME, WIDGETS, TUNER, BATTERY, BLUETOOTH, WIFI, RECORD, EDIT, APPS }

enum class TunerTab { MODE, GRAPHICS, TOUCH, SOUND }

/** Session-scoped sidebar state. Lives as long as the :ui process, reset per session. */
@Singleton
class OverlayState @Inject constructor() {
    val page = mutableStateOf(Page.HOME)
    /** The tile opened into its detail card; null shows all four. */
    val metric = mutableStateOf<MonitorMetric?>(null)
    val tunerTab = mutableStateOf(TunerTab.GRAPHICS)
    val tunerPreview = TunerPreviewController()
    /** In-sidebar quick theme switcher popover visibility. */
    val themePickerOpen = mutableStateOf(false)
    val gameMode = mutableIntStateOf(GameModes.STANDARD)

    val recording = mutableStateOf(false)
    val recordingSinceMs = mutableLongStateOf(0L)
    val recordingPaused = mutableStateOf(false)
    val recordedMs = mutableLongStateOf(0L)

    val statsRecording = mutableStateOf(false)
    val statsSeconds = mutableIntStateOf(0)

    val gestureLock = mutableStateOf(false)
    val keyboard = mutableStateOf(false)
    val showAppShortcuts = mutableStateOf(false)
    /** APPS page purpose: true pins a rail shortcut, false opens the app in a window. */
    val appsPin = mutableStateOf(false)

    /** Set by SessionService for the session's lifetime. */
    var onGestureLock: (Boolean) -> Unit = {}
    var onStatsRecord: (Boolean) -> Unit = {}

    fun open(p: Page) {
        themePickerOpen.value = false
        if (p != Page.TUNER) tunerPreview.dismiss()
        page.value = p
    }
    fun tuner(tab: TunerTab) { tunerTab.value = tab; open(Page.TUNER) }
    fun home() = open(Page.HOME)

    fun reset() {
        page.value = Page.HOME
        metric.value = null
        themePickerOpen.value = false
        keyboard.value = false
        tunerPreview.dismiss()
    }
}
