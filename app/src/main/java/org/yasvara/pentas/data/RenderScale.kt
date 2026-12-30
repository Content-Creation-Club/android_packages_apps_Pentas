/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.data

/** Only the active Android CUSTOM scale, not any intervention supplied by a game mode. */
data class RenderResolutionState(
    val scale: Float = 1f,
    val unavailableReason: String? = null,
) {
    val available get() = unavailableReason == null

    /** Do not exit a custom mode that another client selected or changed. */
    internal fun ownedByPentas(savedScale: String?): Boolean =
        scale < 1f && savedScale?.toFloatOrNull() == scale
}
