/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.benbrowser.core.model.Rgb
import com.benbrowser.core.model.SpaceTheme
import com.benbrowser.core.theme.Gradients

fun Rgb.toColor(): Color = Color(argb)

@Immutable
data class SpaceColors(val start: Color, val end: Color, val onChrome: Color, val accent: Color) {
    val brush: Brush get() = Brush.verticalGradient(listOf(start, end))
}

val LocalSpaceColors = staticCompositionLocalOf { SpaceColors(Color.DarkGray, Color.DarkGray, Color.White, Color(0xFF9F95FF)) }

fun spaceColors(theme: SpaceTheme?, dark: Boolean): SpaceColors {
    val c = Gradients.chromeColors(theme, dark)
    return SpaceColors(c.gradientStart.toColor(), c.gradientEnd.toColor(), c.onChrome.toColor(), c.accent.toColor())
}

/** Material theme tinted by the active space, like Zen tinting its window with the space gradient. */
@Composable
fun BenTheme(theme: SpaceTheme?, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = spaceColors(theme, dark)
    val scheme = if (dark) {
        darkColorScheme(primary = colors.accent, surface = colors.start, background = colors.start, onSurface = colors.onChrome, onBackground = colors.onChrome)
    } else {
        lightColorScheme(primary = colors.accent, surface = colors.start, background = colors.start, onSurface = colors.onChrome, onBackground = colors.onChrome)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalSpaceColors provides colors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
