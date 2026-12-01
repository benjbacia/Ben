/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.persist

import com.benbrowser.core.json.Json
import com.benbrowser.core.json.asObject
import com.benbrowser.core.json.bool
import com.benbrowser.core.json.double
import com.benbrowser.core.json.int
import com.benbrowser.core.json.list
import com.benbrowser.core.json.long
import com.benbrowser.core.json.obj
import com.benbrowser.core.json.str
import com.benbrowser.core.model.AdBlockLevel
import com.benbrowser.core.model.BenSettings
import com.benbrowser.core.model.BenState
import com.benbrowser.core.model.Folder
import com.benbrowser.core.model.GlanceTrigger
import com.benbrowser.core.model.LiveSource
import com.benbrowser.core.model.Rgb
import com.benbrowser.core.model.RoutingRule
import com.benbrowser.core.model.Space
import com.benbrowser.core.model.SpaceTheme
import com.benbrowser.core.model.SplitLayout
import com.benbrowser.core.model.SplitView
import com.benbrowser.core.model.TabKind
import com.benbrowser.core.model.TabMeta
import com.benbrowser.core.model.ThemeColor

/**
 * Saves Ben's state as JSON, the same approach Zen takes with its own session
 * file. The Android layer writes it with AtomicFile and keeps a rolling backup.
 * Unknown or broken entries are skipped on load instead of failing the whole file.
 */
object BenStateCodec {

    const val VERSION = 1

    fun encode(s: BenState): String = Json.stringify(
        linkedMapOf(
            "version" to VERSION,
            "activeSpaceId" to s.activeSpaceId,
            "selectedTabId" to s.selectedTabId,
            "spaces" to s.spaces.map(::space),
            "tabs" to s.tabs.filter { it.glanceParentId == null }.map(::tab),
            "folders" to s.folders.map(::folder),
            "splits" to s.splits.map { linkedMapOf("id" to it.id, "tabIds" to it.tabIds, "layout" to it.layout.name, "weights" to it.weights) },
            "routing" to s.routing.map { linkedMapOf("id" to it.id, "host" to it.host, "spaceId" to it.spaceId, "includeSubdomains" to it.includeSubdomains) },
            "settings" to settings(s.settings),
            "lastSelectedBySpace" to s.lastSelectedBySpace,
        ),
    )

    fun decode(text: String): BenState {
        val o = Json.parse(text).asObject() ?: return BenState()
        val spaces = o.list("spaces").mapNotNull { it.asObject()?.let(::space) }
        val spaceIds = spaces.map { it.id }.toSet()
        val tabs = o.list("tabs").mapNotNull { it.asObject()?.let(::tab) }.filter { it.spaceId == null || it.spaceId in spaceIds }
        val tabIds = tabs.map { it.id }.toSet()
        val folders = o.list("folders").mapNotNull { it.asObject()?.let(::folder) }.filter { it.spaceId in spaceIds }
        return BenState(
            spaces = spaces,
            activeSpaceId = o.str("activeSpaceId")?.takeIf { it in spaceIds } ?: spaces.firstOrNull()?.id,
            tabs = tabs,
            selectedTabId = o.str("selectedTabId")?.takeIf { it in tabIds },
            folders = folders,
            splits = o.list("splits").mapNotNull { it.asObject() }.mapNotNull { sv ->
                val ids = sv.list("tabIds").mapNotNull { it as? String }.filter { it in tabIds }
                if (ids.size < 2) return@mapNotNull null
                val w = sv.list("weights").mapNotNull { (it as? Number)?.toDouble() }
                SplitView(
                    id = sv.str("id") ?: return@mapNotNull null,
                    tabIds = ids,
                    layout = runCatching { SplitLayout.valueOf(sv.str("layout") ?: "") }.getOrDefault(SplitLayout.STACKED),
                    weights = if (w.size == ids.size) w else List(ids.size) { 1.0 / ids.size },
                )
            },
            routing = o.list("routing").mapNotNull { it.asObject() }.mapNotNull { r ->
                RoutingRule(r.str("id") ?: return@mapNotNull null, r.str("host") ?: return@mapNotNull null, r.str("spaceId")?.takeIf { it in spaceIds } ?: return@mapNotNull null, r.bool("includeSubdomains", true))
            },
            settings = o.obj("settings")?.let(::settings) ?: BenSettings(),
            lastSelectedBySpace = o.obj("lastSelectedBySpace")?.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }?.toMap() ?: emptyMap(),
        )
    }

    private fun space(s: Space) = linkedMapOf(
        "id" to s.id, "name" to s.name, "icon" to s.icon, "contextId" to s.contextId,
        "collapsedPinned" to s.collapsedPinned, "theme" to s.theme?.let(::theme),
    )

    private fun space(o: Map<String, Any?>): Space? {
        val id = o.str("id") ?: return null
        return Space(
        id = id,
        name = o.str("name") ?: "Space",
        icon = o.str("icon"),
        theme = o.obj("theme")?.let(::theme),
        contextId = o.str("contextId"),
        collapsedPinned = o.bool("collapsedPinned"),
        )
    }

    private fun theme(t: SpaceTheme) = linkedMapOf(
        "opacity" to t.opacity, "rotation" to t.rotation, "texture" to t.texture,
        "colors" to t.colors.map { linkedMapOf("hex" to it.rgb.hex, "isPrimary" to it.isPrimary, "isCustom" to it.isCustom, "algorithm" to it.algorithm, "lightness" to it.lightness) },
    )

    private fun theme(o: Map<String, Any?>): SpaceTheme = SpaceTheme(
        colors = o.list("colors").mapNotNull { it.asObject() }.mapNotNull { c ->
            ThemeColor(Rgb.fromHex(c.str("hex") ?: "") ?: return@mapNotNull null, c.bool("isPrimary"), c.bool("isCustom"), c.str("algorithm") ?: "", c.int("lightness") ?: 50)
        },
        opacity = o.double("opacity") ?: 0.5,
        rotation = o.int("rotation") ?: 45,
        texture = o.double("texture") ?: 0.0,
    )

    private fun tab(t: TabMeta) = linkedMapOf(
        "id" to t.id, "spaceId" to t.spaceId, "kind" to t.kind.name, "folderId" to t.folderId,
        "pinnedUrl" to t.pinnedUrl, "pinnedTitle" to t.pinnedTitle, "customTitle" to t.customTitle,
        "url" to t.url, "title" to t.title, "contextId" to t.contextId, "unloaded" to t.unloaded, "lastAccess" to t.lastAccess,
    )

    private fun tab(o: Map<String, Any?>): TabMeta? {
        val id = o.str("id") ?: return null
        return TabMeta(
        id = id,
        spaceId = o.str("spaceId"),
        kind = runCatching { TabKind.valueOf(o.str("kind") ?: "NORMAL") }.getOrDefault(TabKind.NORMAL),
        folderId = o.str("folderId"),
        pinnedUrl = o.str("pinnedUrl"),
        pinnedTitle = o.str("pinnedTitle"),
        customTitle = o.str("customTitle"),
        url = o.str("url") ?: "about:blank",
        title = o.str("title") ?: "",
        contextId = o.str("contextId"),
        unloaded = o.bool("unloaded"),
        lastAccess = o.long("lastAccess") ?: 0L,
        )
    }

    private fun folder(f: Folder) = linkedMapOf(
        "id" to f.id, "spaceId" to f.spaceId, "name" to f.name, "parentId" to f.parentId, "icon" to f.icon,
        "collapsed" to f.collapsed, "liveRefreshMinutes" to f.liveRefreshMinutes, "liveLastFetch" to f.liveLastFetch,
        "live" to when (val l = f.live) {
            null -> null
            is LiveSource.Rss -> linkedMapOf("type" to "rss", "feedUrl" to l.feedUrl, "itemLimit" to l.itemLimit, "maxAgeHours" to l.maxAgeHours)
            is LiveSource.GitHub -> linkedMapOf(
                "type" to "github", "username" to l.username, "createdByMe" to l.createdByMe, "assignedToMe" to l.assignedToMe,
                "reviewRequests" to l.reviewRequests, "includeDrafts" to l.includeDrafts, "issues" to l.issues,
            )
        },
    )

    private fun folder(o: Map<String, Any?>): Folder? {
        val live = o.obj("live")?.let { l ->
            when (l.str("type")) {
                "rss" -> LiveSource.Rss(l.str("feedUrl") ?: return@let null, l.int("itemLimit") ?: 10, l.int("maxAgeHours"))
                "github" -> LiveSource.GitHub(l.str("username") ?: "", l.bool("createdByMe", true), l.bool("assignedToMe"), l.bool("reviewRequests"), l.bool("includeDrafts"), l.bool("issues"))
                else -> null
            }
        }
        return Folder(
            id = o.str("id") ?: return null,
            spaceId = o.str("spaceId") ?: return null,
            name = o.str("name") ?: "Folder",
            parentId = o.str("parentId"),
            icon = o.str("icon"),
            collapsed = o.bool("collapsed"),
            live = live,
            liveRefreshMinutes = o.int("liveRefreshMinutes") ?: 30,
            liveLastFetch = o.long("liveLastFetch"),
        )
    }

    private fun settings(s: BenSettings) = linkedMapOf(
        "separateEssentials" to s.separateEssentials, "maxEssentials" to s.maxEssentials, "maxSubfolders" to s.maxSubfolders,
        "maxSplitPanes" to s.maxSplitPanes, "wrapAroundSpaces" to s.wrapAroundSpaces, "compactMode" to s.compactMode,
        "newTabOpensAddressBar" to s.newTabOpensAddressBar, "openNewTabWhenSpaceEmpty" to s.openNewTabWhenSpaceEmpty,
        "glanceTrigger" to s.glanceTrigger.name, "announceRouting" to s.announceRouting, "adBlocking" to s.adBlocking.name, "hideSubscriptionBanners" to s.hideSubscriptionBanners,
    )

    private fun settings(o: Map<String, Any?>): BenSettings {
        val d = BenSettings()
        return BenSettings(
            separateEssentials = o.bool("separateEssentials", d.separateEssentials),
            maxEssentials = (o.int("maxEssentials") ?: d.maxEssentials).coerceIn(1, 24),
            maxSubfolders = (o.int("maxSubfolders") ?: d.maxSubfolders).coerceIn(1, 10),
            maxSplitPanes = (o.int("maxSplitPanes") ?: d.maxSplitPanes).coerceIn(2, 4),
            wrapAroundSpaces = o.bool("wrapAroundSpaces", d.wrapAroundSpaces),
            compactMode = o.bool("compactMode", d.compactMode),
            newTabOpensAddressBar = o.bool("newTabOpensAddressBar", d.newTabOpensAddressBar),
            openNewTabWhenSpaceEmpty = o.bool("openNewTabWhenSpaceEmpty", d.openNewTabWhenSpaceEmpty),
            glanceTrigger = runCatching { GlanceTrigger.valueOf(o.str("glanceTrigger") ?: "") }.getOrDefault(d.glanceTrigger),
            announceRouting = o.bool("announceRouting", d.announceRouting),
            adBlocking = runCatching { AdBlockLevel.valueOf(o.str("adBlocking") ?: "") }.getOrDefault(d.adBlocking),
            hideSubscriptionBanners = o.bool("hideSubscriptionBanners", d.hideSubscriptionBanners),
        )
    }
}
