/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.palette

import com.benbrowser.core.model.BenState
import com.benbrowser.core.model.TabKind
import com.benbrowser.core.state.BenAction
import kotlin.math.ln

/** Browser actions the palette can ask the UI to perform (things outside Ben's own state). */
enum class UiCommand {
    NEW_SPACE_DIALOG, NEW_FOLDER_DIALOG, NEW_SPLIT_PICKER, OPEN_THEME_PICKER, OPEN_LIBRARY,
    OPEN_SETTINGS, OPEN_SPACE_ROUTING, NEW_BOOST, NEW_LITTLE_WINDOW, OPEN_PRIVATE_TAB,
    COPY_URL, RELOAD, RELOAD_BYPASS_CACHE, FIND_IN_PAGE, SCREENSHOT, PRINT, SHARE,
    MANAGE_EXTENSIONS, REOPEN_CLOSED_TAB, DUPLICATE_TAB, NEXT_TAB, PREVIOUS_TAB,
    THEME_AUTOMATIC, THEME_LIGHT, THEME_DARK, IMPORT_FROM_ZEN,
}

sealed class PaletteOutcome {
    data class Dispatch(val action: BenAction) : PaletteOutcome()
    data class Ui(val command: UiCommand) : PaletteOutcome()
}

data class PaletteCommand(
    val id: String,
    val title: String,
    val keywords: List<String> = emptyList(),
    val outcome: PaletteOutcome,
)

data class PaletteMatch(val command: PaletteCommand, val score: Double)

/**
 * Zen's quick actions, typed in the address bar after ">". Titles are English
 * defaults; the Android layer swaps them for localized strings by [PaletteCommand.id].
 */
object CommandPalette {

    const val PREFIX = ">"

    fun isPaletteQuery(input: String): Boolean = input.trimStart().startsWith(PREFIX)

    fun commands(state: BenState): List<PaletteCommand> {
        val tab = state.tab(state.selectedTabId)
        val list = ArrayList<PaletteCommand>()
        fun ui(id: String, title: String, cmd: UiCommand, vararg kw: String) = list.add(PaletteCommand(id, title, kw.toList(), PaletteOutcome.Ui(cmd)))
        fun act(id: String, title: String, action: BenAction, vararg kw: String) = list.add(PaletteCommand(id, title, kw.toList(), PaletteOutcome.Dispatch(action)))

        act("toggle-compact-mode", "Toggle Compact Mode", BenAction.UpdateSettings(state.settings.copy(compactMode = !state.settings.compactMode)), "hide", "toolbar", "fullscreen")
        val nextLevel = if (state.settings.adBlocking == com.benbrowser.core.model.AdBlockLevel.OFF) com.benbrowser.core.model.AdBlockLevel.STANDARD else com.benbrowser.core.model.AdBlockLevel.OFF
        act("toggle-ad-blocking", if (nextLevel == com.benbrowser.core.model.AdBlockLevel.OFF) "Turn Off Ad Blocking" else "Turn On Ad Blocking", BenAction.UpdateSettings(state.settings.copy(adBlocking = nextLevel)), "ads", "ublock", "blocker")
        act(
            "toggle-subscription-banners",
            if (state.settings.hideSubscriptionBanners) "Show Subscription Banners" else "Hide Subscription Banners",
            BenAction.UpdateSettings(state.settings.copy(hideSubscriptionBanners = !state.settings.hideSubscriptionBanners)),
            "paywall", "newsletter", "popup", "annoyances",
        )
        ui("open-theme-picker", "Open Theme Picker", UiCommand.OPEN_THEME_PICKER, "gradient", "color")
        ui("open-library", "Open Library", UiCommand.OPEN_LIBRARY, "history", "downloads")
        ui("new-split-view", "New Split View", UiCommand.NEW_SPLIT_PICKER, "split", "side by side")
        state.selectedTabId?.let { id -> state.splitFor(id)?.let { act("unsplit-view", "Expand Current View", BenAction.Unsplit(it.id), "unsplit") } }
        ui("new-space", "New Space", UiCommand.NEW_SPACE_DIALOG, "workspace")
        ui("new-folder", "New Folder", UiCommand.NEW_FOLDER_DIALOG)
        act("collapse-all-folders", "Collapse All Folders", BenAction.SetAllFoldersCollapsed(true, state.activeSpaceId))
        act("expand-all-folders", "Expand All Folders", BenAction.SetAllFoldersCollapsed(false, state.activeSpaceId))
        ui("copy-current-url", "Copy Current URL", UiCommand.COPY_URL, "link")
        ui("settings", "Settings", UiCommand.OPEN_SETTINGS, "preferences")
        ui("open-private-tab", "Open Private Tab", UiCommand.OPEN_PRIVATE_TAB, "incognito")
        ui("new-little-window", "New Little Ben", UiCommand.NEW_LITTLE_WINDOW, "quick", "lookup")
        ui("open-space-routing", "Open Space Routing", UiCommand.OPEN_SPACE_ROUTING, "rules")
        ui("new-boost", "New Boost", UiCommand.NEW_BOOST, "style", "zap")
        if (state.spaces.size > 1) {
            act("next-space", "Next Space", BenAction.NextSpace)
            act("previous-space", "Previous Space", BenAction.PreviousSpace)
        }
        act("clear-tabs", "Clear Unpinned Tabs", BenAction.ClearSpace(state.activeSpaceId), "close all")
        ui("reopen-closed-tab", "Reopen Closed Tab", UiCommand.REOPEN_CLOSED_TAB, "undo")
        ui("next-tab", "Next Tab", UiCommand.NEXT_TAB)
        ui("previous-tab", "Previous Tab", UiCommand.PREVIOUS_TAB)
        ui("import-from-zen", "Import from Zen", UiCommand.IMPORT_FROM_ZEN, "migrate")
        ui("theme-automatic", "Switch to Automatic Appearance", UiCommand.THEME_AUTOMATIC)
        ui("theme-light", "Switch to Light Mode", UiCommand.THEME_LIGHT)
        ui("theme-dark", "Switch to Dark Mode", UiCommand.THEME_DARK)
        ui("manage-extensions", "Manage Extensions", UiCommand.MANAGE_EXTENSIONS, "add-ons")

        if (tab != null) {
            act("close-tab", "Close Tab", BenAction.CloseTab(tab.id))
            ui("duplicate-tab", "Duplicate Current Tab", UiCommand.DUPLICATE_TAB)
            ui("reload-tab", "Reload Tab", UiCommand.RELOAD, "refresh")
            ui("reload-tab-without-cache", "Reload Tab Without Cache", UiCommand.RELOAD_BYPASS_CACHE, "hard refresh")
            ui("find-in-page", "Find in Page", UiCommand.FIND_IN_PAGE, "search")
            ui("capture-screenshot", "Capture Screenshot", UiCommand.SCREENSHOT)
            ui("print", "Print", UiCommand.PRINT, "pdf")
            ui("share", "Share", UiCommand.SHARE)
            when (tab.kind) {
                TabKind.NORMAL -> {
                    act("pin-tab", "Pin Tab", BenAction.PinTab(tab.id))
                    act("add-to-essentials", "Add to Essentials", BenAction.AddToEssentials(tab.id))
                }
                TabKind.PINNED -> {
                    act("unpin-tab", "Unpin Tab", BenAction.UnpinTab(tab.id))
                    act("add-to-essentials", "Add to Essentials", BenAction.AddToEssentials(tab.id))
                    act("reset-pinned-tab", "Reset Pinned Tab", BenAction.ResetPinnedTab(tab.id))
                }
                TabKind.ESSENTIAL -> {
                    act("remove-from-essentials", "Remove from Essentials", BenAction.RemoveFromEssentials(tab.id))
                    act("reset-pinned-tab", "Reset Pinned Tab", BenAction.ResetPinnedTab(tab.id))
                }
            }
        }
        for (space in state.spaces) {
            if (space.id != state.activeSpaceId) {
                act("focus-space:${space.id}", "Focus on ${space.name}", BenAction.SwitchSpace(space.id), "space", "switch")
                if (tab != null && tab.kind != TabKind.ESSENTIAL) {
                    act("move-to-space:${space.id}", "Move Tab to ${space.name}", BenAction.MoveTabToSpace(tab.id, space.id), "space")
                }
            }
        }
        return list
    }

    /** Ranks commands for what the user typed, with ">" optional. */
    fun search(state: BenState, input: String, usage: UsageStats = UsageStats(), limit: Int = 8): List<PaletteMatch> {
        val query = input.trim().removePrefix(PREFIX).trim().lowercase()
        return commands(state).mapNotNull { cmd ->
            val text = textScore(query, cmd) ?: return@mapNotNull null
            PaletteMatch(cmd, text + usage.boost(cmd.id))
        }.sortedByDescending { it.score }.take(limit)
    }

    private fun textScore(query: String, cmd: PaletteCommand): Double? {
        if (query.isEmpty()) return 0.0
        val title = cmd.title.lowercase()
        val words = title.split(' ', '-')
        return when {
            title.startsWith(query) -> 100.0
            words.any { it.startsWith(query) } -> 80.0
            title.contains(query) -> 60.0
            cmd.keywords.any { it.startsWith(query) } -> 50.0
            initials(words).startsWith(query) -> 45.0
            isSubsequence(query, title) -> 20.0 + 10.0 * query.length / title.length
            else -> null
        }
    }

    private fun initials(words: List<String>) = words.filter { it.isNotEmpty() }.joinToString("") { it.first().toString() }

    private fun isSubsequence(q: String, t: String): Boolean {
        var i = 0
        for (c in t) if (i < q.length && q[i] == c) i++
        return i == q.length
    }
}

/**
 * Learns which actions the user picks, like Zen's results learner. Ids that
 * contain a space id ("focus-space:<id>") are counted per space.
 */
data class UsageStats(val counts: Map<String, Int> = emptyMap()) {
    fun record(commandId: String): UsageStats = copy(counts = counts + (commandId to (counts[commandId] ?: 0) + 1))

    /** At most about 25 points, so a much better text match still wins. */
    fun boost(commandId: String): Double = (ln(1.0 + (counts[commandId] ?: 0)) * 8.0).coerceAtMost(25.0)
}
