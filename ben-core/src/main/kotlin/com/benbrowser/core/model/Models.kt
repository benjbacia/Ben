/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.model

/**
 * Ben Browser's own data, kept alongside Firefox's tab state.
 *
 * Fenix's BrowserStore stays the owner of tab sessions (what is loaded, the
 * engine, history). Ben keeps what Zen adds on top: which space a tab is in,
 * whether it is pinned or an Essential, its folder, its pinned URL and its
 * custom title. Tabs are matched by the BrowserStore tab id.
 */

/** A colour as 0-255 channels. */
data class Rgb(val r: Int, val g: Int, val b: Int) {
    init {
        require(r in 0..255 && g in 0..255 && b in 0..255) { "RGB out of range: $r,$g,$b" }
    }

    /** 0xAARRGGBB with full alpha, as Android's Color ints use. */
    val argb: Int get() = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    val hex: String get() = String.format("#%02x%02x%02x", r, g, b)

    companion object {
        fun fromHex(hex: String): Rgb? {
            val h = hex.removePrefix("#")
            if (h.length != 6) return null
            val v = h.toIntOrNull(16) ?: return null
            return Rgb((v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF)
        }
    }
}

/** One dot in Zen's gradient picker. */
data class ThemeColor(
    val rgb: Rgb,
    val isPrimary: Boolean = false,
    val isCustom: Boolean = false,
    /** The harmony that produced this colour ("complementary", "triadic", ...), empty when picked by hand. */
    val algorithm: String = "",
    /** 0-100. */
    val lightness: Int = 50,
)

/** A space's look: Zen's gradient theme. */
data class SpaceTheme(
    val colors: List<ThemeColor> = emptyList(),
    /** 0.0-1.0, how strongly the gradient tints the browser chrome. */
    val opacity: Double = 0.5,
    /** Gradient angle in degrees. */
    val rotation: Int = 45,
    /** 0.0-1.0 grain texture amount. */
    val texture: Double = 0.0,
) {
    val primary: Rgb? get() = (colors.firstOrNull { it.isPrimary } ?: colors.firstOrNull())?.rgb
}

data class Space(
    val id: String,
    val name: String,
    /** An emoji or a short icon name; null shows the space's first letter. */
    val icon: String? = null,
    val theme: SpaceTheme? = null,
    /**
     * GeckoView context id used for this space's tabs, so each space can keep
     * its own cookies and logins (Zen's "container per space"). Null = default.
     */
    val contextId: String? = null,
    val collapsedPinned: Boolean = false,
)

enum class TabKind { NORMAL, PINNED, ESSENTIAL }

data class TabMeta(
    /** The BrowserStore tab id. */
    val id: String,
    /** Null only for Essentials when Essentials are shared across spaces. */
    val spaceId: String?,
    val kind: TabKind = TabKind.NORMAL,
    val folderId: String? = null,
    /** The page this pinned tab or Essential returns to ("reset pinned tab"). */
    val pinnedUrl: String? = null,
    val pinnedTitle: String? = null,
    /** Set by the user with Rename; shown instead of the page title. */
    val customTitle: String? = null,
    val url: String = "about:blank",
    val title: String = "",
    val contextId: String? = null,
    /** Pinned tabs and Essentials are unloaded instead of closed. */
    val unloaded: Boolean = false,
    /** A Glance tab floating over [glanceParentId]; not listed in the drawer. */
    val glanceParentId: String? = null,
    val lastAccess: Long = 0L,
) {
    val isPinnedLike: Boolean get() = kind != TabKind.NORMAL
    val displayTitle: String get() = customTitle ?: title.ifBlank { url }

    /** True when a pinned tab has wandered away from its pinned page. */
    val awayFromPinnedUrl: Boolean
        get() = isPinnedLike && pinnedUrl != null && sameDocument(pinnedUrl, url).not()

    private fun sameDocument(a: String, b: String): Boolean =
        a.substringBefore('#').trimEnd('/') == b.substringBefore('#').trimEnd('/')
}

/** A live folder fills itself from a feed instead of from the user's tabs. */
sealed class LiveSource {
    data class Rss(val feedUrl: String, val itemLimit: Int = 10, val maxAgeHours: Int? = null) : LiveSource()

    data class GitHub(
        val username: String,
        val createdByMe: Boolean = true,
        val assignedToMe: Boolean = false,
        val reviewRequests: Boolean = false,
        val includeDrafts: Boolean = false,
        val issues: Boolean = false,
    ) : LiveSource()
}

data class Folder(
    val id: String,
    val spaceId: String,
    val name: String,
    val parentId: String? = null,
    val icon: String? = null,
    val collapsed: Boolean = false,
    val live: LiveSource? = null,
    val liveRefreshMinutes: Int = 30,
    val liveLastFetch: Long? = null,
    val liveError: String? = null,
)

/** Zen's split layouts: side by side ("vsep"), stacked ("hsep"), or a grid. */
enum class SplitLayout(val zenName: String) {
    SIDE_BY_SIDE("vsep"),
    STACKED("hsep"),
    GRID("grid");

    companion object {
        fun fromZen(name: String?): SplitLayout = values().firstOrNull { it.zenName == name } ?: SIDE_BY_SIDE
    }
}

data class SplitView(
    val id: String,
    val tabIds: List<String>,
    val layout: SplitLayout = SplitLayout.STACKED,
    /** Relative pane sizes, same order as [tabIds]; they always sum to 1. */
    val weights: List<Double> = List(tabIds.size) { 1.0 / tabIds.size },
)

/** "Links from github.com open in the Work space". */
data class RoutingRule(
    val id: String,
    val host: String,
    val spaceId: String,
    val includeSubdomains: Boolean = true,
)

enum class GlanceTrigger { LONG_PRESS_MENU, DOUBLE_TAP, OFF }

/** How hard Ben blocks ads; see com.benbrowser.core.adblock.AdBlock. */
enum class AdBlockLevel { OFF, STANDARD, STRICT }

data class BenSettings(
    /** Zen's `zen.workspaces.separate-essentials` (on by default): each space has its own Essentials. */
    val separateEssentials: Boolean = true,
    /** Zen's `zen.tabs.essentials.max`. */
    val maxEssentials: Int = 12,
    /** Zen's `zen.folders.max-subfolders`. */
    val maxSubfolders: Int = 5,
    /** Zen allows 4; phones default to 2 to save memory. */
    val maxSplitPanes: Int = 2,
    /** Zen's `zen.workspaces.wrap-around-navigation`. */
    val wrapAroundSpaces: Boolean = true,
    /** Hide the toolbars until the user scrolls up or swipes from the edge. */
    val compactMode: Boolean = false,
    /** Zen's `zen.urlbar.replace-newtab`: a new tab opens the address bar. */
    val newTabOpensAddressBar: Boolean = true,
    /** Zen's `zen.workspaces.open-new-tab-if-last-unpinned-tab-is-closed`. */
    val openNewTabWhenSpaceEmpty: Boolean = false,
    val glanceTrigger: GlanceTrigger = GlanceTrigger.LONG_PRESS_MENU,
    /** Show a snackbar when a link is routed to another space. */
    val announceRouting: Boolean = true,
    /** On by default: Gecko's ad list plus uBlock Origin. */
    val adBlocking: AdBlockLevel = AdBlockLevel.STANDARD,
    /**
     * Hide subscription nag bars, "articles left" counters and newsletter
     * pop-ups. Full-page paywalls are left alone.
     */
    val hideSubscriptionBanners: Boolean = true,
)

/** What "Clear" closed, so Undo can bring it back. */
data class ClearedTabs(val spaceId: String, val tabs: List<TabMeta>)

data class BenState(
    val spaces: List<Space> = emptyList(),
    val activeSpaceId: String? = null,
    /** Ordered: the order inside each section of the drawer follows this list. */
    val tabs: List<TabMeta> = emptyList(),
    val selectedTabId: String? = null,
    val folders: List<Folder> = emptyList(),
    val splits: List<SplitView> = emptyList(),
    val routing: List<RoutingRule> = emptyList(),
    val settings: BenSettings = BenSettings(),
    val lastCleared: ClearedTabs? = null,
    /** The tab that was last selected in each space, so switching back restores it. */
    val lastSelectedBySpace: Map<String, String> = emptyMap(),
) {
    fun space(id: String?): Space? = spaces.firstOrNull { it.id == id }
    fun tab(id: String?): TabMeta? = tabs.firstOrNull { it.id == id }
    fun folder(id: String?): Folder? = folders.firstOrNull { it.id == id }
    val activeSpace: Space? get() = space(activeSpaceId)
    fun splitFor(tabId: String): SplitView? = splits.firstOrNull { tabId in it.tabIds }
}
