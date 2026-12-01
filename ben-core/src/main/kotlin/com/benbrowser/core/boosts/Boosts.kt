/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.boosts

import com.benbrowser.core.json.Json
import com.benbrowser.core.json.asObject
import com.benbrowser.core.json.bool
import com.benbrowser.core.json.double
import com.benbrowser.core.json.list
import com.benbrowser.core.json.str
import com.benbrowser.core.model.Rgb
import com.benbrowser.core.state.SpaceRouter

enum class TextCase(val css: String?) { ORIGINAL(null), UPPER("uppercase"), LOWER("lowercase"), CAPITALIZE("capitalize") }

/**
 * A Boost: Zen's per-site makeover. On desktop Zen applies colour filters
 * inside the engine; Ben applies the same ideas as CSS from a built-in
 * WebExtension, so it works with Mozilla's stock GeckoView.
 */
data class Boost(
    val id: String,
    val domain: String,
    val name: String = domain,
    val enabled: Boolean = true,
    /** 0.5-1.5, 1.0 = unchanged. */
    val brightness: Double = 1.0,
    val contrast: Double = 1.0,
    /** 0.0 = grey, 1.0 = original. */
    val saturation: Double = 1.0,
    /** Shift every hue so the page leans toward this colour; null = off. */
    val tint: Rgb? = null,
    /** Smart dark mode for sites without one. */
    val invert: Boolean = false,
    val fontFamily: String? = null,
    /** 0.8-1.6, 1.0 = unchanged. */
    val textScale: Double = 1.0,
    val textCase: TextCase = TextCase.ORIGINAL,
    /** CSS selectors of elements the user Zapped. */
    val zapped: List<String> = emptyList(),
    val customCss: String = "",
    val author: String? = null,
)

object BoostCss {

    /** The stylesheet the extension injects for [boost]; empty when it changes nothing. */
    fun generate(boost: Boost): String {
        if (!boost.enabled) return ""
        val sb = StringBuilder()
        val filters = buildList {
            if (boost.invert) { add("invert(1)"); add("hue-rotate(180deg)") }
            if (boost.brightness != 1.0) add("brightness(${fmt(boost.brightness.coerceIn(0.3, 2.0))})")
            if (boost.contrast != 1.0) add("contrast(${fmt(boost.contrast.coerceIn(0.3, 2.0))})")
            if (boost.saturation != 1.0) add("saturate(${fmt(boost.saturation.coerceIn(0.0, 2.0))})")
            boost.tint?.let { add("sepia(0.35)"); add("hue-rotate(${tintRotation(it)}deg)") }
        }
        if (filters.isNotEmpty()) {
            sb.append("html { filter: ").append(filters.joinToString(" ")).append(" !important; }\n")
            if (boost.invert) {
                // Re-invert media so photos and video look normal under the dark filter.
                sb.append("img, video, picture, canvas, iframe, svg image, [style*=\"background-image\"] { filter: invert(1) hue-rotate(180deg) !important; }\n")
            }
        }
        if (boost.fontFamily != null || boost.textCase != TextCase.ORIGINAL) {
            sb.append("body, body *:not(code):not(pre):not(kbd):not(samp):not([class*=\"icon\"]):not([class*=\"Icon\"]) {")
            boost.fontFamily?.let { sb.append(" font-family: ").append(cssString(it)).append(", sans-serif !important;") }
            boost.textCase.css?.let { sb.append(" text-transform: ").append(it).append(" !important;") }
            sb.append(" }\n")
        }
        if (boost.textScale != 1.0) {
            sb.append("html { zoom: ").append(fmt(boost.textScale.coerceIn(0.5, 2.0))).append(" !important; }\n")
        }
        val safeSelectors = boost.zapped.filter(::isSafeSelector)
        if (safeSelectors.isNotEmpty()) {
            sb.append(safeSelectors.joinToString(",\n")).append(" { display: none !important; }\n")
        }
        if (boost.customCss.isNotBlank()) sb.append(boost.customCss.trim()).append('\n')
        return sb.toString()
    }

    /** The active Boost for a page, matching the domain and its subdomains. */
    fun forUrl(boosts: List<Boost>, url: String): Boost? {
        val host = SpaceRouter.hostOf(url) ?: return null
        return boosts.filter { it.enabled && (host == it.domain || host.endsWith("." + it.domain)) }.maxByOrNull { it.domain.length }
    }

    /** Rejects selectors that could break out of the rule they are placed in. */
    fun isSafeSelector(selector: String): Boolean =
        selector.isNotBlank() && selector.length <= 500 && selector.none { it == '{' || it == '}' || it == ';' } && !selector.contains("</")

    private fun tintRotation(c: Rgb): Int {
        // sepia() lands near 38°; rotate from there to the tint's hue.
        val hue = com.benbrowser.core.theme.Colors.toHsl(c).h
        return ((hue - 38 + 360) % 360).toInt()
    }

    private fun fmt(d: Double) = String.format(java.util.Locale.ROOT, "%.2f", d).trimEnd('0').trimEnd('.')

    /** Font names keep only letters, digits, spaces, '-', '_' and '.', so nothing can escape the rule. */
    private fun cssString(s: String) = "\"" + s.filter { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' || it == '.' }.trim().take(100) + "\""
}

/** Boost export and import, compatible across Ben installs (Zen's share format needs Zen's server). */
object BoostCodec {
    fun encode(b: Boost): String = Json.stringify(
        linkedMapOf(
            "format" to "ben-boost-1",
            "id" to b.id, "domain" to b.domain, "name" to b.name, "enabled" to b.enabled,
            "brightness" to b.brightness, "contrast" to b.contrast, "saturation" to b.saturation,
            "tint" to b.tint?.hex, "invert" to b.invert, "fontFamily" to b.fontFamily,
            "textScale" to b.textScale, "textCase" to b.textCase.name, "zapped" to b.zapped,
            "customCss" to b.customCss, "author" to b.author,
        ),
    )

    fun decode(text: String): Boost? {
        val o = runCatching { Json.parse(text).asObject() }.getOrNull() ?: return null
        if (o.str("format") != "ben-boost-1") return null
        val domain = o.str("domain")?.let(SpaceRouter::normalizeHost)?.ifEmpty { null } ?: return null
        return Boost(
            id = o.str("id") ?: java.util.UUID.randomUUID().toString(),
            domain = domain,
            name = o.str("name") ?: domain,
            enabled = o.bool("enabled", true),
            brightness = o.double("brightness") ?: 1.0,
            contrast = o.double("contrast") ?: 1.0,
            saturation = o.double("saturation") ?: 1.0,
            tint = o.str("tint")?.let(Rgb::fromHex),
            invert = o.bool("invert"),
            fontFamily = o.str("fontFamily"),
            textScale = o.double("textScale") ?: 1.0,
            textCase = runCatching { TextCase.valueOf(o.str("textCase") ?: "ORIGINAL") }.getOrDefault(TextCase.ORIGINAL),
            zapped = o.list("zapped").mapNotNull { it as? String }.filter(BoostCss::isSafeSelector),
            customCss = o.str("customCss") ?: "",
            author = o.str("author"),
        )
    }
}
