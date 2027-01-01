/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface

private val MenuShape = RoundedCornerShape(20.dp)

/**
 * A menu hung from a button of the Immersive look. It floats in a window of its own, so it is the
 * real refracting glass, as the sheets are, and not Material's raised plate.
 */
@Composable
internal fun ImmersiveDropdownMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.immersiveGlassSurface(MenuShape, thick = true),
        shape = MenuShape,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        content = content,
    )
}
