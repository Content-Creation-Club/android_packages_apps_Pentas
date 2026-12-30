/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.session

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.os.SystemClock
import android.os.UserHandle
import android.view.Display
import javax.inject.Inject
import javax.inject.Singleton

/** Published on the main thread and read by the display worker and library. */
@Singleton
class ActiveSessionStore @Inject constructor() {
    private data class Session(val packageName: String, val startElapsedMs: Long)

    @Volatile private var session: Session? = null

    val currentPackage: String? get() = session?.packageName
    val startElapsedMs: Long get() = session?.startElapsedMs ?: 0L
    val isLive: Boolean get() = session != null

    /** Resolve the bound game, not the floating app that might currently have focus. */
    fun visibleTask(): ActivityManager.RunningTaskInfo? {
        val pkg = currentPackage ?: return null
        return ActivityTaskManager.getService().getTasks(10, false, false, Display.DEFAULT_DISPLAY)
            .firstOrNull {
                it.userId == UserHandle.myUserId() && it.isVisibleRequested &&
                    it.topActivity?.packageName == pkg && it.taskId >= 0
            }
    }

    fun start(packageName: String) {
        session = Session(packageName, SystemClock.elapsedRealtime())
    }

    fun stop() {
        session = null
    }
}
