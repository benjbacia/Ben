/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.theme

import com.benbrowser.core.json.Json
import com.benbrowser.core.json.asObject
import com.benbrowser.core.json.double
import com.benbrowser.core.json.int
import com.benbrowser.core.json.list
import com.benbrowser.core.json.str
import com.benbrowser.core.model.Rgb
import com.benbrowser.core.model.SpaceTheme
import com.benbrowser.core.model.ThemeColor

enum class Density { COMPACT, NORMAL, ROOMY }

/**
 * Ben's answer to Zen Mods. Zen mods restyle the desktop interface with CSS;
 * Ben's interface is native, so a theme pack sets what the native UI can use:
 * a gradient, corner radius, row density, and optional CSS applied to web
 * pages through the Boosts extension.
 */
data class ThemePack(
    val id: String,
    val name: String,
    val author: String? = null,
    val version: String = "1.0",
    val theme: SpaceTheme? = null,
    val cornerRadiusDp: Int = 10,
    val density: Density = Density.NORMAL,
    val pageCss: String = "",
) {
    /** Drawer row height for this density. */
    val rowHeightDp: Int get() = when (density) { Density.COMPACT -> 36; Density.NORMAL -> 44; Density.ROOMY -> 52 }
}

object ThemePacks {
    const val FORMAT = "ben-theme-pack-1"

    /**
     * Reads a pack:
     * {"format":"ben-theme-pack-1","id":"...","name":"...","colors":["#7b5cff","#ff8a5c"],
     *  "opacity":0.6,"rotation":30,"cornerRadius":14,"density":"compact","pageCss":"..."}
     */
    fun parse(text: String): ThemePack? {
        val o = runCatching { Json.parse(text).asObject() }.getOrNull() ?: return null
        if (o.str("format") != FORMAT) return null
        val id = o.str("id")?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,64}")) } ?: return null
        val colors = o.list("colors").mapNotNull { (it as? String)?.let(Rgb::fromHex) }.take(3)
        val theme = if (colors.isEmpty()) null else SpaceTheme(
            colors = colors.mapIndexed { i, c -> ThemeColor(c, isPrimary = i == 0, isCustom = true) },
            opacity = (o.double("opacity") ?: 0.5).coerceIn(0.0, 1.0),
            rotation = o.int("rotation") ?: 45,
            texture = (o.double("texture") ?: 0.0).coerceIn(0.0, 1.0),
        )
        return ThemePack(
            id = id,
            name = o.str("name")?.take(60) ?: id,
            author = o.str("author")?.take(60),
            version = o.str("version") ?: "1.0",
            theme = theme,
            cornerRadiusDp = (o.int("cornerRadius") ?: 10).coerceIn(0, 28),
            density = when (o.str("density")?.lowercase()) { "compact" -> Density.COMPACT; "roomy" -> Density.ROOMY; else -> Density.NORMAL },
            pageCss = (o.str("pageCss") ?: "").take(20_000),
        )
    }

    fun encode(p: ThemePack): String = Json.stringify(
        linkedMapOf(
            "format" to FORMAT, "id" to p.id, "name" to p.name, "author" to p.author, "version" to p.version,
            "colors" to (p.theme?.colors?.map { it.rgb.hex } ?: emptyList<String>()),
            "opacity" to p.theme?.opacity, "rotation" to p.theme?.rotation, "texture" to p.theme?.texture,
            "cornerRadius" to p.cornerRadiusDp, "density" to p.density.name.lowercase(), "pageCss" to p.pageCss,
        ),
    )
}
