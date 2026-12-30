/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

import android.app.GameManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Per-user game preferences shared with the window manager and App Scheduling. */
@Singleton
class AppLists @Inject constructor(@ApplicationContext private val context: Context) {
    private val resolver = context.contentResolver
    private val pm = context.packageManager
    // Android has one active mode per game. Serialize mode and custom scale read-modify-writes.
    internal val gameModeDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val modeChanges = CoroutineScope(gameModeDispatcher)

    /** A launchable app as the list screen shows it. */
    data class Row(val app: AppTraits, val label: String, val isGame: Boolean)

    fun state() = AppListState(gameSpace().entries(), autoGames)

    var autoGames: Boolean
        get() = Settings.System.getInt(resolver, KEY_AUTO_DETECT, 1) != 0
        set(on) {
            Settings.System.putInt(resolver, KEY_AUTO_DETECT, if (on) 1 else 0)
        }

    fun isGame(pkg: String): Boolean = info(pkg)?.let { state().isGame(it.traits()) } == true

    private fun preference(pkg: String) = GameSpaceCodec.parseGames(get(KEY_GAME_LIST))[pkg]

    fun gameMode(pkg: String) = preference(pkg)?.takeIf { it in GameModes.ALL } ?: GameModes.STANDARD

    /** GameManager persists modes. A custom render scale owns its slot until explicitly reset. */
    fun applyGameMode(pkg: String, previous: Int? = null) {
        modeChanges.launch {
            val preferred = preference(pkg)
            if (preferred == null && previous == null) return@launch
            val games = context.getSystemService(GameManager::class.java) ?: return@launch
            try {
                val info = games.getGameModeInfo(pkg) ?: return@launch
                val mode = GameModes.platformMode(
                    preferred, previous, info.activeGameMode, info.availableGameModes,
                )
                if (mode != null) games.setGameMode(pkg, mode)
            } catch (e: RuntimeException) {
                Log.w("Pentas", "Could not update Android game mode for $pkg", e)
            }
        }
    }

    @Synchronized
    fun setGameMode(pkg: String, mode: Int) {
        val lists = gameSpace()
        val detected = pkg !in lists.games && autoGames && info(pkg)?.let { AppClassifier.isGame(it) } == true
        putGameSpace(pkg, lists, lists.withMode(pkg, mode, detected))
    }

    @Synchronized
    fun resetGameMode(pkg: String) {
        val lists = gameSpace()
        putGameSpace(pkg, lists, lists.withMode(pkg, GameModes.STANDARD))
    }

    @Synchronized
    fun setGame(pkg: String, game: Boolean) {
        val app = info(pkg)?.traits() ?: return
        val lists = gameSpace()
        putGameSpace(pkg, lists, lists.withGame(pkg, game, detected = app.game))
    }

    /** Every app with a launcher entry except Pentas, sorted by label. Blocking: call off main. */
    fun rows(state: AppListState = state()): List<Row> =
        launchable()
            .map { val app = it.traits(); Row(app, it.loadLabel(pm).toString(), state.isGame(app)) }
            .sortedBy { it.label.lowercase() }

    /** Installed games with a launcher entry. Blocking: call off main. */
    fun games(): Map<String, Int> {
        val lists = gameSpace()
        val state = AppListState(lists.entries(), autoGames)
        return launchable().mapNotNull { app ->
            if (!state.isGame(app.traits())) return@mapNotNull null
            app.packageName to (lists.games[app.packageName] ?: GameModes.STANDARD)
        }.toMap()
    }

    private fun launchable(): List<ApplicationInfo> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0)
            .mapNotNull { it.activityInfo?.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
    }

    private fun gameSpace() = GameSpaceLists(
        games = GameSpaceCodec.parseGames(get(KEY_GAME_LIST)),
        denied = GameSpaceCodec.parseDenied(get(KEY_DENIED_LIST)),
    )

    private fun putGameSpace(pkg: String, before: GameSpaceLists, after: GameSpaceLists) {
        if (after.games != before.games && put(KEY_GAME_LIST, GameSpaceCodec.formatGames(after.games))) {
            applyGameMode(pkg, before.games[pkg])
        }
        if (after.denied != before.denied) put(KEY_DENIED_LIST, GameSpaceCodec.formatDenied(after.denied))
    }

    private fun info(pkg: String) = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()

    private fun ApplicationInfo.traits() =
        AppTraits(packageName, AppClassifier.isGame(this))

    private fun get(key: String) = Settings.System.getString(resolver, key)

    private fun put(key: String, value: String) = Settings.System.putString(resolver, key, value)

    companion object {
        /** Settings.System keys observed by PentasSessionBinder. */
        const val KEY_GAME_LIST = "gamespace_game_list"
        const val KEY_DENIED_LIST = "gamespace_denied_list"
        const val KEY_AUTO_DETECT = "gamespace_auto_game_detect"
    }
}
