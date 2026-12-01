/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.palette

/**
 * Keyboard shortcuts for tablets and Chromebooks with a physical keyboard,
 * following Zen's defaults where Android allows. Each maps to a palette
 * command id, so a shortcut does exactly what the matching palette entry does.
 */
data class KeyCombo(val key: String, val ctrl: Boolean = false, val shift: Boolean = false, val alt: Boolean = false) {
    override fun toString(): String = buildString {
        if (ctrl) append("Ctrl+")
        if (alt) append("Alt+")
        if (shift) append("Shift+")
        append(key.uppercase())
    }

    companion object {
        /** Parses "Ctrl+Shift+E" (case-insensitive; "Cmd" and "Meta" count as Ctrl). */
        fun parse(text: String): KeyCombo? {
            val parts = text.split('+').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) return null
            var ctrl = false; var shift = false; var alt = false
            for (p in parts.dropLast(1)) when (p.lowercase()) {
                "ctrl", "control", "cmd", "meta" -> ctrl = true
                "shift" -> shift = true
                "alt", "option" -> alt = true
                else -> return null
            }
            return KeyCombo(parts.last().lowercase(), ctrl, shift, alt)
        }
    }
}

object Shortcuts {
    val defaults: Map<KeyCombo, String> = linkedMapOf(
        KeyCombo("s", ctrl = true, alt = true) to "toggle-compact-mode",
        KeyCombo("e", ctrl = true, shift = true) to "add-to-essentials",
        KeyCombo("d", ctrl = true, shift = true) to "pin-tab",
        KeyCombo("w", ctrl = true) to "close-tab",
        KeyCombo("t", ctrl = true, shift = true) to "reopen-closed-tab",
        KeyCombo("r", ctrl = true) to "reload-tab",
        KeyCombo("r", ctrl = true, shift = true) to "reload-tab-without-cache",
        KeyCombo("f", ctrl = true) to "find-in-page",
        KeyCombo("c", ctrl = true, shift = true) to "copy-current-url",
        KeyCombo("tab", ctrl = true) to "next-tab",
        KeyCombo("tab", ctrl = true, shift = true) to "previous-tab",
        KeyCombo("]", ctrl = true, alt = true) to "next-space",
        KeyCombo("[", ctrl = true, alt = true) to "previous-space",
        KeyCombo("+", ctrl = true, alt = true) to "new-split-view",
        KeyCombo("-", ctrl = true, alt = true) to "unsplit-view",
        KeyCombo("l", ctrl = true, alt = true) to "new-little-window",
        KeyCombo("b", ctrl = true, shift = true) to "open-library",
        KeyCombo(",", ctrl = true) to "settings",
    )

    /** User overrides replace or remove (empty id) defaults. */
    fun effective(overrides: Map<KeyCombo, String> = emptyMap()): Map<KeyCombo, String> {
        val m = LinkedHashMap(defaults)
        for ((k, v) in overrides) {
            if (v.isEmpty()) m.remove(k) else {
                m.entries.removeAll { it.value == v } // one combo per command
                m[k] = v
            }
        }
        return m
    }

    fun commandFor(combo: KeyCombo, overrides: Map<KeyCombo, String> = emptyMap()): String? = effective(overrides)[combo]

    /** Ctrl+1 to Ctrl+9 jump to the nth space, as in Zen. */
    fun spaceIndexFor(combo: KeyCombo): Int? =
        if (combo.ctrl && !combo.shift && !combo.alt && combo.key.length == 1 && combo.key[0] in '1'..'9') combo.key[0] - '1' else null
}
