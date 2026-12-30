/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

import android.app.GameManager
import android.app.GameModeConfiguration
import android.app.GameModeInfo
import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.yasvara.pentas.data.settings.TouchSettingsStore
import org.yasvara.pentas.display.DisplayColorManager
import org.yasvara.pentas.session.ActiveSessionStore
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PerAppSettingStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val io: SettingsIO,
    private val settings: AppSettings,
    private val session: ActiveSessionStore,
    private val touch: TouchSettingsStore,
    private val lists: AppLists,
    private val angle: AngleDriver,
) {
    private val display by lazy { DisplayColorManager(context) }
    private val games = context.getSystemService(GameManager::class.java)

    fun gameBypass(pkg: String) = settings.observable.boolean("pentas_bypass:$pkg", false)

    fun gameMode(pkg: String) = lists.gameMode(pkg)
    fun setGameMode(pkg: String, mode: Int) = lists.setGameMode(pkg, mode)

    private fun GameModeInfo?.renderState(): RenderResolutionState {
        if (this == null) return RenderResolutionState(
            unavailableReason = "Android game modes and render scaling are unavailable for this app.",
        )
        if (GameManager.GAME_MODE_CUSTOM !in availableGameModes || !isDownscalingAllowed) {
            return RenderResolutionState(unavailableReason = "This game does not allow render scaling.")
        }
        val scale = if (activeGameMode == GameManager.GAME_MODE_CUSTOM) {
            getGameModeConfiguration(GameManager.GAME_MODE_CUSTOM)?.scalingFactor
        } else null
        return RenderResolutionState(scale ?: 1f)
    }

    /** Blocking (GameManager binder call): call off main. */
    fun resolutionState(pkg: String): RenderResolutionState = try {
        games?.getGameModeInfo(pkg).renderState()
    } catch (e: RuntimeException) {
        Log.w("Pentas", "Could not read Android game settings for $pkg", e)
        RenderResolutionState(unavailableReason = "Could not read Android game settings.")
    }

    suspend fun setResolution(pkg: String, scale: Float): RenderResolutionState =
        withContext(lists.gameModeDispatcher) { updateScale(pkg, scale) }

    private fun updateScale(pkg: String, scale: Float, reset: Boolean = false): RenderResolutionState {
        try {
            val saved = io.getPerAppString(KEY_RESOLUTION, pkg, "").ifEmpty { null }
            val info = games?.getGameModeInfo(pkg)
            val current = info.renderState()
            val owned = current.ownedByPentas(saved)
            if (reset && !owned) {
                if (saved != null) io.putPerApp(KEY_RESOLUTION, pkg, null)
                return current
            }
            if (games == null || info == null || !current.available || current.scale == scale) return current

            val custom = info.activeGameMode == GameManager.GAME_MODE_CUSTOM
            if (owned && scale == 1f) {
                val preferred = gameMode(pkg).takeIf { it in info.availableGameModes }
                games.setGameMode(pkg, preferred ?: GameManager.GAME_MODE_STANDARD)
            } else {
                // Android replaces the whole config, including the existing FPS override.
                val config = info.getGameModeConfiguration(GameManager.GAME_MODE_CUSTOM)
                val builder = if (config != null) GameModeConfiguration.Builder(config)
                    else GameModeConfiguration.Builder()
                games.updateCustomGameModeConfiguration(pkg, builder.setScalingFactor(scale).build())
                if (!custom) games.setGameMode(pkg, GameManager.GAME_MODE_CUSTOM)
            }
            val applied = resolutionState(pkg)
            if (applied.available && applied.scale == scale) {
                val marker = scale.takeIf { it < 1f && (!custom || owned) }?.toString()
                if (marker != saved) io.putPerApp(KEY_RESOLUTION, pkg, marker)
            }
            return applied
        } catch (e: RuntimeException) {
            Log.w("Pentas", "Could not update render scale for $pkg", e)
            return resolutionState(pkg)
        }
    }

    val displayStyles get() = display.styles
    fun displayStyle(pkg: String) = io.getPerAppInt(KEY_DISPLAY_STYLE, pkg, 0)
        .takeIf { mode -> displayStyles.any { it.second == mode } } ?: 0

    fun setDisplayStyle(pkg: String, mode: Int) {
        io.putPerApp(KEY_DISPLAY_STYLE, pkg, mode.takeIf { it > 0 })
        if (session.currentPackage == pkg) display.applyStyle(mode)
    }

    fun applySession(pkg: String) {
        if (session.currentPackage != pkg) return
        lists.applyGameMode(pkg)
        display.applyStyle(displayStyle(pkg))
    }

    fun clearSession() = display.restore()

    suspend fun removeAllForPackage(pkg: String) {
        lists.resetGameMode(pkg)
        gameBypass(pkg).set(false)
        setDisplayStyle(pkg, 0)
        if (angle.get(pkg) != AngleDriver.DEFAULT) angle.set(pkg, AngleDriver.DEFAULT)
        touch.removeAll(pkg)
        // Finish a requested reset even when the user leaves the activity during the binder call.
        withContext(NonCancellable + lists.gameModeDispatcher) { updateScale(pkg, 1f, reset = true) }
    }

    companion object {
        private const val KEY_RESOLUTION = "pentas_game_resolution"
        private const val KEY_DISPLAY_STYLE = "pentas_display_style"
    }
}
