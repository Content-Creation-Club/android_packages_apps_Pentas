/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

import android.app.GameManager
import android.app.GameModeConfiguration
import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import org.yasvara.pentas.data.settings.TouchSettingsStore
import org.yasvara.pentas.device.PlatformSupport
import org.yasvara.pentas.display.DisplayColorManager
import org.yasvara.pentas.session.ActiveSessionStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class PerAppSettingStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val io: SettingsIO,
    private val session: ActiveSessionStore,
    private val touch: TouchSettingsStore,
    private val lists: AppLists,
    private val angle: AngleDriver,
) {
    private val display by lazy { DisplayColorManager(context) }
    fun gameMode(pkg: String) = lists.gameMode(pkg)

    fun setGameMode(pkg: String, mode: Int) = lists.setGameMode(pkg, mode)

    /**
     * Render scale. Yasvara's PentasService resizes the game's buffers live from [KEY_RESOLUTION]
     * and can supersample. Elsewhere GameManagerService applies it through the game's custom
     * game mode on the next start, and keeps it across reboots; the key is written too, so the
     * choice carries over once PentasService exists.
     */
    fun resolution(pkg: String) = resolutionState(pkg).scale.toString()

    /** Blocking (GameManager binder calls): call off main. */
    fun resolutionState(pkg: String): RenderResolutionState {
        if (PlatformSupport.pentasService) {
            return RenderResolutionState(
                scale = normalizeRenderScale(io.getPerAppString(KEY_RESOLUTION, pkg, "1.0"), SUPERSAMPLE_MAX),
                available = true, live = true, max = SUPERSAMPLE_MAX,
            )
        }
        return runCatching {
            val games = context.getSystemService(GameManager::class.java)
                ?: return@runCatching RenderResolutionState(unavailableReason = "Render resolution is unavailable on this ROM.")
            val info = games.getGameModeInfo(pkg)
                ?: return@runCatching RenderResolutionState(unavailableReason = "Android does not support render resolution for this app.")
            val scale = if (info.activeGameMode == GameManager.GAME_MODE_CUSTOM) {
                info.getGameModeConfiguration(GameManager.GAME_MODE_CUSTOM)?.scalingFactor ?: 1f
            } else 1f
            val available = GameManager.GAME_MODE_CUSTOM in info.availableGameModes && info.isDownscalingAllowed
            RenderResolutionState(
                scale = normalizeRenderScale(scale.toString()),
                available = available,
                unavailableReason = if (available) null else "This game does not allow render resolution changes.",
            )
        }.getOrElse {
            Log.w("Pentas", "Render resolution support for $pkg could not be checked", it)
            RenderResolutionState(unavailableReason = "Render resolution is unavailable on this ROM.")
        }
    }

    /** Blocking: call off main. False when the scale could not be applied. */
    fun setResolution(pkg: String, factor: String): Boolean {
        val state = resolutionState(pkg)
        if (!state.available) return false
        val scale = normalizeRenderScale(factor, state.max)
        if (!state.live && !applyResolution(pkg, scale)) return false
        io.putPerApp(KEY_RESOLUTION, pkg, encodeRenderScale(scale, state.max).takeIf { it != "1.0" })
        return true
    }

    /** Takes effect the next time the game starts; GameManagerService keeps it across reboots. */
    private fun applyResolution(pkg: String, scale: Float): Boolean =
        runCatching {
            val games = context.getSystemService(GameManager::class.java) ?: return@runCatching false
            val safeScale = normalizeRenderScale(scale.toString())
            if (safeScale < 1f) {
                games.updateCustomGameModeConfiguration(
                    pkg, GameModeConfiguration.Builder().setScalingFactor(safeScale).build(),
                )
                games.setGameMode(pkg, GameManager.GAME_MODE_CUSTOM)
            } else if (games.getGameMode(pkg) == GameManager.GAME_MODE_CUSTOM) {
                games.setGameMode(pkg, GameManager.GAME_MODE_STANDARD)
            }
            val applied = resolutionState(pkg)
            applied.available && abs(applied.scale - safeScale) < 0.001f
        }.onFailure { Log.w("Pentas", "Render scale for $pkg not applied", it) }.getOrDefault(false)

    val displayStyles get() = display.styles
    fun displayStyle(pkg: String) = io.getPerAppInt(KEY_DISPLAY_STYLE, pkg, 0)
        .takeIf { mode -> displayStyles.any { it.second == mode } } ?: 0

    fun setDisplayStyle(pkg: String, mode: Int) {
        io.putPerApp(KEY_DISPLAY_STYLE, pkg, mode.takeIf { it > 0 })
        if (session.currentPackage == pkg) display.applyStyle(mode)
    }

    fun applySession(pkg: String) = display.applyStyle(displayStyle(pkg))

    fun clearSession() = display.restore()

    fun removeAllForPackage(pkg: String) {
        setGameMode(pkg, GameModes.STANDARD)
        setDisplayStyle(pkg, 0)
        if (io.getPerAppString(KEY_RESOLUTION, pkg, "") != "") setResolution(pkg, "1.0")
        if (angle.get(pkg) != AngleDriver.DEFAULT) angle.set(pkg, AngleDriver.DEFAULT)
        touch.removeAll(pkg)
    }

    companion object {
        const val KEY_RESOLUTION = "pentas_game_resolution"
        private const val SUPERSAMPLE_MAX = 2f
        private const val KEY_DISPLAY_STYLE = "pentas_display_style"
    }
}
