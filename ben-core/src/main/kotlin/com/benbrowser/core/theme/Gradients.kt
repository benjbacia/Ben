/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.theme

import com.benbrowser.core.model.Rgb
import com.benbrowser.core.model.SpaceTheme
import com.benbrowser.core.model.ThemeColor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Zen's colour harmonies, with the same hue offsets as ZenGradientGenerator.colorHarmonies. */
enum class Harmony(val zenName: String, val angles: List<Int>) {
    COMPLEMENTARY("complementary", listOf(180)),
    SINGLE_ANALOGOUS("singleAnalogous", listOf(310)),
    SPLIT_COMPLEMENTARY("splitComplementary", listOf(150, 210)),
    ANALOGOUS("analogous", listOf(50, 310)),
    TRIADIC("triadic", listOf(120, 240)),
    FLOATING("floating", emptyList()),
}

data class Hsl(val h: Double, val s: Double, val l: Double)

object Colors {

    fun toHsl(c: Rgb): Hsl {
        val r = c.r / 255.0; val g = c.g / 255.0; val b = c.b / 255.0
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val l = (mx + mn) / 2
        if (mx == mn) return Hsl(0.0, 0.0, l)
        val d = mx - mn
        val s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> ((g - b) / d + (if (g < b) 6 else 0))
            g -> ((b - r) / d + 2)
            else -> ((r - g) / d + 4)
        } * 60
        return Hsl(h, s, l)
    }

    fun fromHsl(hsl: Hsl): Rgb {
        val h = ((hsl.h % 360) + 360) % 360 / 360.0
        val s = hsl.s.coerceIn(0.0, 1.0); val l = hsl.l.coerceIn(0.0, 1.0)
        if (s == 0.0) { val v = (l * 255).roundToInt(); return Rgb(v, v, v) }
        val q = if (l < 0.5) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        fun hue(t0: Double): Double {
            var t = t0
            if (t < 0) t += 1.0
            if (t > 1) t -= 1.0
            return when {
                t < 1.0 / 6 -> p + (q - p) * 6 * t
                t < 1.0 / 2 -> q
                t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6
                else -> p
            }
        }
        return Rgb((hue(h + 1.0 / 3) * 255).roundToInt(), (hue(h) * 255).roundToInt(), (hue(h - 1.0 / 3) * 255).roundToInt())
    }

    /** WCAG relative luminance, 0 (black) to 1 (white). */
    fun luminance(c: Rgb): Double {
        fun ch(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(c.r) + 0.7152 * ch(c.g) + 0.0722 * ch(c.b)
    }

    fun contrast(a: Rgb, b: Rgb): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** Black or white, whichever reads better on [background]. */
    fun onColor(background: Rgb): Rgb =
        if (contrast(background, Rgb(0, 0, 0)) >= contrast(background, Rgb(255, 255, 255))) Rgb(0, 0, 0) else Rgb(255, 255, 255)

    fun mix(a: Rgb, b: Rgb, t: Double): Rgb {
        val k = t.coerceIn(0.0, 1.0)
        return Rgb(
            (a.r + (b.r - a.r) * k).roundToInt(),
            (a.g + (b.g - a.g) * k).roundToInt(),
            (a.b + (b.b - a.b) * k).roundToInt(),
        )
    }
}

object Gradients {

    /** Builds a space theme from one picked colour and a harmony, like Zen's picker. */
    fun harmonize(primary: Rgb, harmony: Harmony, opacity: Double = 0.5, rotation: Int = 45, texture: Double = 0.0): SpaceTheme {
        val base = Colors.toHsl(primary)
        val lightness = (base.l * 100).roundToInt()
        val colors = mutableListOf(ThemeColor(primary, isPrimary = true, lightness = lightness))
        for (angle in harmony.angles) {
            colors.add(ThemeColor(Colors.fromHsl(base.copy(h = base.h + angle)), algorithm = harmony.zenName, lightness = lightness))
        }
        return SpaceTheme(colors, opacity.coerceIn(0.0, 1.0), rotation, texture.coerceIn(0.0, 1.0))
    }

    /** Which harmony a saved theme most likely came from (for re-opening the picker). */
    fun detectHarmony(theme: SpaceTheme): Harmony {
        val algo = theme.colors.firstOrNull { it.algorithm.isNotEmpty() }?.algorithm
        return Harmony.values().firstOrNull { it.zenName == algo } ?: if (theme.colors.size <= 1) Harmony.FLOATING else Harmony.FLOATING
    }

    /**
     * Toolbar and drawer colours for a theme, blended over the system background
     * the way Zen tints its window. Returns ARGB-ready colours.
     */
    fun chromeColors(theme: SpaceTheme?, darkMode: Boolean): ChromeColors {
        val background = if (darkMode) Rgb(28, 27, 34) else Rgb(242, 240, 245)
        val primary = theme?.primary ?: return ChromeColors(background, background, Colors.onColor(background), accent = if (darkMode) Rgb(160, 150, 255) else Rgb(90, 70, 220))
        val strength = (theme.opacity * if (darkMode) 0.55 else 0.45).coerceIn(0.0, 1.0)
        val start = Colors.mix(background, primary, strength)
        val endColor = theme.colors.getOrNull(1)?.rgb ?: primary
        val end = Colors.mix(background, endColor, strength * 0.8)
        val surface = Colors.mix(start, end, 0.5)
        val hsl = Colors.toHsl(primary)
        val accent = Colors.fromHsl(hsl.copy(s = max(hsl.s, 0.45), l = if (darkMode) 0.72 else 0.42))
        return ChromeColors(start, end, Colors.onColor(surface), accent)
    }

    /** Whether Zen would treat this theme as dark ("shouldBeDarkMode"). */
    fun isDark(theme: SpaceTheme?): Boolean = theme?.primary?.let { Colors.luminance(it) < 0.25 } ?: false

    /** Distance between two hues in degrees (0-180). */
    fun hueDistance(a: Double, b: Double): Double { val d = abs(a - b) % 360; return if (d > 180) 360 - d else d }
}

data class ChromeColors(val gradientStart: Rgb, val gradientEnd: Rgb, val onChrome: Rgb, val accent: Rgb)
