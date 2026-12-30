/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppListStateTest {

    private val game = AppTraits("com.game", game = true)
    private val chat = AppTraits("com.chat", game = false)
    private val apps = listOf(game, chat)

    @Test
    fun detectionWithoutEntries() {
        val s = AppListState()
        assertTrue(s.isGame(game))
        assertFalse(s.isGame(chat))
        assertFalse(s.copy(autoGames = false).isGame(game))
    }

    @Test
    fun removedOnlyCountsWhenDetectionWouldPickIt() {
        val s = AppListState(games = mapOf("com.game" to false, "com.chat" to false))
        assertTrue(s.removed(game))
        assertFalse(s.removed(chat))
        assertFalse(s.copy(autoGames = false).removed(game))
    }

    @Test
    fun gameSpaceCodecMatchesSessionBinder() {
        // PentasSessionBinder keeps only pkg=digits entries with a plain package name.
        assertEquals(mapOf("a.b" to 1, "c" to 2), GameSpaceCodec.parseGames("a.b=1;bad pkg=1;c=2;d=x;e;=1;f=1=2"))
        assertEquals(setOf("a", "b.c"), GameSpaceCodec.parseDenied(" a ;b.c;;bad-pkg"))
        assertEquals(emptyMap<String, Int>(), GameSpaceCodec.parseGames(null))
        assertEquals("a=1;b=2", GameSpaceCodec.formatGames(linkedMapOf("a" to 1, "b" to 2)))
        assertEquals("a;b", GameSpaceCodec.formatDenied(linkedSetOf("a", "b")))
    }

    @Test
    fun gameSpaceNeverWritesZeroOrSpaces() {
        // Any listed package is a game to the session binder, including "=0".
        assertEquals("a=1", GameSpaceCodec.formatGames(mapOf("a" to 0)))
        val lists = GameSpaceLists(games = linkedMapOf("com.game" to 2, "com.chat" to 1))
            .withGame("com.game", game = false, detected = true)
            .withGame("com.chat", game = false, detected = false)
            .withGame("com.new", game = true, detected = false)
        val games = GameSpaceCodec.formatGames(lists.games)
        val denied = GameSpaceCodec.formatDenied(lists.denied)
        assertEquals("com.new=1", games)
        assertEquals("com.game;com.chat", denied)
        assertFalse(games.contains(' ') || denied.contains(' ') || games.contains("=0"))
    }

    @Test
    fun explicitMembershipOverridesDetection() {
        val starts = listOf(
            GameSpaceLists(),
            GameSpaceLists(games = mapOf("com.game" to 2)),
            GameSpaceLists(games = mapOf("com.chat" to 1), denied = setOf("com.game")),
        )
        for (start in starts) for (auto in listOf(true, false)) for (app in apps) for (game in listOf(true, false)) {
            val moved = start.withGame(app.pkg, game, detected = app.game)
            val state = AppListState(games = moved.entries(), autoGames = auto)
            assertEquals("$app game=$game from $start", game, state.isGame(app))
            // A listed game keeps its mode; putting one back lifts the removal.
            if (game) {
                assertEquals(start.games[app.pkg] ?: GameModes.STANDARD, moved.games[app.pkg])
                assertFalse(app.pkg in moved.denied)
            }
        }
    }

    @Test
    fun detectedGamesStayImplicitAndRespectRemovals() {
        val lists = GameSpaceLists(denied = setOf("com.other"))
        val state = AppListState(lists.entries())
        assertTrue(state.isGame(game))
        assertFalse(state.isGame(game.copy(pkg = "com.other")))
        assertFalse(state.copy(autoGames = false).isGame(game))
        assertEquals(lists, lists.withMode(game.pkg, GameModes.STANDARD))
    }

    @Test
    fun modeChangesOnlyAListedGame() {
        val lists = GameSpaceLists(linkedMapOf("a" to 1, "b" to 2, "c" to 4), setOf("d"))
        val updated = lists.withMode("a", GameModes.BATTERY)
        assertEquals("a=3;b=2;c=4", GameSpaceCodec.formatGames(updated.games))
        assertEquals(lists.denied, updated.denied)
        assertEquals(updated, updated.withMode("a", 0))
        assertEquals(updated, updated.withMode("d", 1))
        assertEquals(updated, updated.withMode("new", 2))
    }

    @Test
    fun explicitModeOnDetectedGameRespectsRemoval() {
        val lists = GameSpaceLists()
        val first = lists.withMode(game.pkg, GameModes.PERFORMANCE, detected = true)
        assertEquals(mapOf(game.pkg to GameModes.PERFORMANCE), first.games)
        val removed = first.withGame(game.pkg, game = false, detected = true)
        val reset = removed.withMode(game.pkg, GameModes.STANDARD, detected = true)
        assertEquals(removed, reset)
        assertFalse(AppListState(reset.entries()).isGame(game))
    }

    @Test
    fun applyOnlySupportedModesAndKeepCustomResolution() {
        val available = intArrayOf(1, 2, 4)
        assertEquals(2, GameModes.platformMode(2, null, 1, available))
        assertEquals(null, GameModes.platformMode(2, 1, 4, available))
        assertEquals(null, GameModes.platformMode(3, null, 1, available))
        assertEquals(null, GameModes.platformMode(1, null, 1, available))
        assertEquals(null, GameModes.platformMode(null, null, 2, available))
        assertEquals(null, GameModes.platformMode(null, 3, 2, available))
        assertEquals(1, GameModes.platformMode(null, 2, 2, available))
        assertEquals(1, GameModes.platformMode(3, 2, 2, available))
    }

    @Test
    fun manualAdditionKeepsPreferencesWithoutPlatformModes() {
        val lists = GameSpaceLists().withGame(chat.pkg, game = true, detected = false)
            .withMode(chat.pkg, GameModes.BATTERY)
        assertTrue(AppListState(lists.entries(), autoGames = false).isGame(chat))
        assertEquals(GameModes.BATTERY, lists.games[chat.pkg])
        assertEquals(null, GameModes.platformMode(GameModes.BATTERY, 1, 0, intArrayOf()))
    }

    @Test
    fun modeChangesAndRemovalNeverReplaceCustom() {
        val available = intArrayOf(1, 2, 3, 4)
        var lists = GameSpaceLists(mapOf(game.pkg to GameModes.STANDARD))
        for (mode in listOf(2, 3, 1, 3, 2)) {
            val before = lists.games[game.pkg]
            lists = lists.withMode(game.pkg, mode)
            assertEquals(mode, lists.games[game.pkg])
            assertEquals(null, GameModes.platformMode(mode, before, 4, available))
        }
        assertEquals(null, GameModes.platformMode(null, lists.games[game.pkg], 4, available))
    }
}
