/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

/** What the automatic detection sees in an app ([AppClassifier]). */
data class AppTraits(val pkg: String, val game: Boolean)

/** Mode values shared with GameSpace. */
object GameModes {
    const val STANDARD = 1
    const val PERFORMANCE = 2
    const val BATTERY = 3
    val ALL = listOf(STANDARD, PERFORMANCE, BATTERY)

    fun nameOf(mode: Int) = when (mode) {
        PERFORMANCE -> "Performance"
        BATTERY -> "Battery saver"
        else -> "Standard"
    }

    /** Only replace a mode this list can own. Unsupported preferences still inform App Scheduling. */
    fun platformMode(preferred: Int?, previous: Int?, active: Int, available: IntArray): Int? {
        if (active !in ALL) return null
        val target = when {
            preferred != null && preferred in ALL && preferred in available -> preferred
            previous == active && STANDARD in available -> STANDARD
            else -> return null
        }
        return target.takeUnless { it == active }
    }
}

/** Removing a game moves it to the denied list. A zero mode would still count as a game. */
data class GameSpaceLists(
    val games: Map<String, Int> = emptyMap(),
    val denied: Set<String> = emptySet(),
) {
    /** The lists as [AppListState.games] reads them: listed = true, taken out = false. */
    fun entries(): Map<String, Boolean> = LinkedHashMap<String, Boolean>().apply {
        denied.forEach { put(it, false) }
        games.keys.forEach { put(it, true) }
    }

    /**
     * Makes [pkg] a game ([game]) or not. A user-added game is standard; a listed one keeps its
     * mode. Taking out a listed or [detected] game denies it, so auto-detection leaves it out.
     */
    fun withGame(pkg: String, game: Boolean, detected: Boolean): GameSpaceLists = when {
        !GameSpaceCodec.valid(pkg) -> this
        game -> copy(games = games + (pkg to (games[pkg] ?: GameModes.STANDARD)), denied = denied - pkg)
        pkg in games || detected -> copy(games = games - pkg, denied = denied + pkg)
        else -> this
    }

    fun withMode(pkg: String, mode: Int, detected: Boolean = false): GameSpaceLists {
        if (mode !in GameModes.ALL || games[pkg] == mode) return this
        if (pkg !in games && (!detected || pkg in denied || !GameSpaceCodec.valid(pkg))) return this
        return copy(games = games + (pkg to mode))
    }
}

/** Wire form of [GameSpaceLists], validated as PentasSessionBinder parses it. */
object GameSpaceCodec {
    private val PKG = Regex("[a-zA-Z0-9_.]+")
    private val MODE = Regex("\\d+")

    fun valid(pkg: String) = PKG.matches(pkg)

    fun parseGames(raw: String?): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        raw?.split(';')?.forEach { entry ->
            val parts = entry.split('=')
            if (parts.size == 2 && PKG.matches(parts[0]) && MODE.matches(parts[1])) {
                out[parts[0]] = parts[1].toIntOrNull() ?: GameModes.STANDARD
            }
        }
        return out
    }

    /** Any listed package is a game to the session binder, even with a mode of zero. */
    fun formatGames(games: Map<String, Int>): String =
        games.entries.filter { valid(it.key) }.joinToString(";") { (pkg, mode) -> "$pkg=${mode.coerceAtLeast(GameModes.STANDARD)}" }

    fun parseDenied(raw: String?): Set<String> =
        raw?.split(';')?.map { it.trim() }?.filterTo(LinkedHashSet()) { valid(it) } ?: emptySet()

    fun formatDenied(denied: Set<String>): String = denied.filter { valid(it) }.joinToString(";")
}

/** Explicit membership wins over removal, then auto-detection. */
data class AppListState(
    val games: Map<String, Boolean> = emptyMap(),
    val autoGames: Boolean = true,
) {
    fun isGame(app: AppTraits): Boolean = games[app.pkg] ?: (autoGames && app.game)

    fun removed(app: AppTraits): Boolean = games[app.pkg] == false && autoGames && app.game
}
