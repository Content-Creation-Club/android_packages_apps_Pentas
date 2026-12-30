// Copyright (C) 2026 YorokobiMaster
// SPDX-License-Identifier: Apache-2.0
package org.yasvara.pentas.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchProfileTest {
    private val empty = TouchProfile()
    private val defaults = TouchProfile(reportHz = 300, edge = 3, tolerance = 4, aimSensitivity = 2)

    @Test fun inheritedValuesFollowEditsWithoutFillingGameFields() {
        val game = TouchProfile(edge = 0, tolerance = 1)
        assertEquals(defaults.copy(edge = 0, tolerance = 1), game.resolve(defaults))
        val edited = defaults.copy(reportHz = 240, edge = 2, aimSensitivity = 3)
        assertEquals(edited.copy(edge = 0, tolerance = 1), game.resolve(edited))
        assertEquals(game, game.resolve(empty))
        assertEquals(empty, empty.resolve(empty))
    }

    @Test fun gamePresetHidesManualValuesButKeepsTapStability() {
        val game = TouchProfile(stable = false, aimSensitivity = 4, tapStability = 0)
        val base = defaults.copy(tapStability = 2)
        assertEquals(
            TouchProfile(reportHz = 300, edge = 3, stable = false, tapStability = 0),
            game.resolve(base),
        )
        assertEquals(
            defaults.copy(aimSensitivity = 4, tapStability = 0),
            game.copy(stable = null).resolve(base),
        )
    }

    @Test fun manualTrackingOverridesInheritedPresetWithoutUnhidingItsOldSliders() {
        val preset = defaults.copy(stable = true, tapStability = 2)
        val game = TouchProfile(aimSensitivity = 0)
        assertEquals(
            TouchProfile(reportHz = 300, edge = 3, aimSensitivity = 0, tapStability = 2),
            game.resolve(preset),
        )
        assertEquals(
            TouchProfile(reportHz = 300, edge = 3, stable = true, tapStability = 4),
            TouchProfile(tapStability = 4).resolve(preset),
        )
    }
}
