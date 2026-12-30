/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderScaleTest {
    @Test fun resetOnlyReleasesTheScalePentasActivated() {
        val current = RenderResolutionState(scale = 0.75f)
        assertTrue(current.ownedByPentas("0.75"))
        assertFalse(current.ownedByPentas(null))
        assertFalse(current.ownedByPentas("not-a-number"))
        assertFalse(current.ownedByPentas("0.5"))
        assertFalse(RenderResolutionState().ownedByPentas("1.0"))
    }
}
