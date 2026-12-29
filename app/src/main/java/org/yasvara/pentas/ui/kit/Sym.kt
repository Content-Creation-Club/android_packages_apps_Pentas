/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.ui.kit

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import org.yasvara.pentas.R

/** Material Symbols (rounded, filled) used by the app screens, bundled as local vectors. */
object Sym {
    val Add: ImageVector @Composable get() = ImageVector.vectorResource(R.drawable.sym_add)
    val ArrowBack: ImageVector @Composable get() = ImageVector.vectorResource(R.drawable.sym_arrow_back)
    val AspectRatio: ImageVector @Composable get() = ImageVector.vectorResource(R.drawable.sym_aspect_ratio)
    val Delete: ImageVector @Composable get() = ImageVector.vectorResource(R.drawable.sym_delete)
    val GraphicEq: ImageVector @Composable get() = ImageVector.vectorResource(R.drawable.sym_graphic_eq)
    val KeyboardArrowRight: ImageVector @Composable get() = ImageVector.vectorResource(R.drawable.sym_keyboard_arrow_right)
    val TouchApp: ImageVector @Composable get() = ImageVector.vectorResource(R.drawable.sym_touch_app)
}
