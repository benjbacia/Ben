/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.state

import com.benbrowser.core.model.BenState
import com.benbrowser.core.model.Folder
import com.benbrowser.core.model.RoutingRule
import com.benbrowser.core.model.Space
import com.benbrowser.core.model.SplitView
import com.benbrowser.core.model.TabKind
import com.benbrowser.core.model.TabMeta

/** A row in the pinned area: either a tab or a folder with its children. */
sealed class PinnedNode {
    data class Tab(val tab: TabMeta) : PinnedNode()
    data class FolderNode(val folder: Folder, val depth: Int, val children: List<PinnedNode>) : PinnedNode()
}

/** A row in today's tabs: a single tab or a split view shown as one entry. */
sealed class TabRow {
    data class Single(val tab: TabMeta) : TabRow()
    data class Split(val split: SplitView, val tabs: List<TabMeta>) : TabRow()
}

/** Everything the tab drawer shows for one space, top to bottom. */
data class DrawerModel(
    val space: Space,
    val essentials: List<TabMeta>,
    val pinned: List<PinnedNode>,
    val tabs: List<TabRow>,
    val selectedTabId: String?,
)

object Selectors {

    fun essentials(state: BenState, spaceId: String?): List<TabMeta> = state.tabs.filter {
        it.kind == TabKind.ESSENTIAL &&
            (!state.settings.separateEssentials || it.spaceId == spaceId || it.spaceId == null)
    }

    fun pinnedTabs(state: BenState, spaceId: String): List<TabMeta> =
        state.tabs.filter { it.kind == TabKind.PINNED && it.spaceId == spaceId }

    fun normalTabs(state: BenState, spaceId: String): List<TabMeta> =
        state.tabs.filter { it.kind == TabKind.NORMAL && it.spaceId == spaceId && it.glanceParentId == null }

    fun tabsInSpace(state: BenState, spaceId: String): List<TabMeta> =
        state.tabs.filter { it.spaceId == spaceId }

    /** The Glance floating over [parentTabId], if any. */
    fun glanceFor(state: BenState, parentTabId: String?): TabMeta? =
        if (parentTabId == null) null else state.tabs.firstOrNull { it.glanceParentId == parentTabId }

    fun folderDepth(state: BenState, folderId: String?): Int {
        var depth = 0
        var current = state.folder(folderId)
        val seen = HashSet<String>()
        while (current != null && seen.add(current.id)) {
            depth++
            current = state.folder(current.parentId)
        }
        return depth
    }

    /** How many levels a folder's subtree has below it (0 for a leaf folder). */
    fun subtreeHeight(state: BenState, folderId: String): Int {
        val children = state.folders.filter { it.parentId == folderId }
        return if (children.isEmpty()) 0 else 1 + children.maxOf { subtreeHeight(state, it.id) }
    }

    fun descendantFolderIds(state: BenState, folderId: String): Set<String> {
        val out = LinkedHashSet<String>()
        fun walk(id: String) {
            state.folders.filter { it.parentId == id }.forEach { if (out.add(it.id)) walk(it.id) }
        }
        walk(folderId)
        return out
    }

    fun pinnedTree(state: BenState, spaceId: String): List<PinnedNode> {
        fun build(parentId: String?, depth: Int): List<PinnedNode> {
            val folders = state.folders.filter { it.spaceId == spaceId && it.parentId == parentId }
                .map { PinnedNode.FolderNode(it, depth, build(it.id, depth + 1)) }
            val tabs = state.tabs.filter {
                it.kind == TabKind.PINNED && it.spaceId == spaceId && it.folderId == parentId
            }.map { PinnedNode.Tab(it) }
            return folders + tabs
        }
        return build(null, 0)
    }

    fun tabRows(state: BenState, spaceId: String): List<TabRow> {
        val rows = ArrayList<TabRow>()
        val shownSplits = HashSet<String>()
        for (tab in normalTabs(state, spaceId)) {
            val split = state.splitFor(tab.id)
            if (split == null) {
                rows.add(TabRow.Single(tab))
            } else if (shownSplits.add(split.id)) {
                rows.add(TabRow.Split(split, split.tabIds.mapNotNull { state.tab(it) }))
            }
        }
        return rows
    }

    fun drawer(state: BenState, spaceId: String? = state.activeSpaceId): DrawerModel? {
        val space = state.space(spaceId) ?: return null
        return DrawerModel(
            space = space,
            essentials = essentials(state, space.id),
            pinned = pinnedTree(state, space.id),
            tabs = tabRows(state, space.id),
            selectedTabId = state.selectedTabId,
        )
    }

    /** Tabs a one-finger "next tab" gesture walks through: Essentials and Glance tabs are skipped, as in Zen. */
    fun cycleOrder(state: BenState, spaceId: String): List<TabMeta> =
        pinnedTabs(state, spaceId) + normalTabs(state, spaceId)
}

object SpaceRouter {

    /** The host of a URL in lower case without "www.", or null for non-web URLs. */
    fun hostOf(url: String): String? {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = url.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null
        var rest = url.substring(schemeEnd + 3)
        rest = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        rest = rest.substringAfterLast('@') // drop credentials
        if (rest.startsWith("[")) return rest.substringBefore(']') + "]" // IPv6
        rest = rest.substringBefore(':').lowercase().trimEnd('.')
        return normalizeHost(rest).ifEmpty { null }
    }

    /** "https://www.GitHub.com/x" or "GitHub.com" both become "github.com". */
    fun normalizeHost(input: String): String {
        var h = input.trim().lowercase()
        if (h.contains("://")) h = h.substringAfter("://")
        h = h.substringBefore('/').substringBefore(':').trimEnd('.')
        if (h.startsWith("www.")) h = h.removePrefix("www.")
        return h
    }

    fun matches(rule: RoutingRule, host: String): Boolean =
        host == rule.host || (rule.includeSubdomains && host.endsWith("." + rule.host))

    /** The space a link should open in, using the most specific matching rule. */
    fun route(state: BenState, url: String): Space? {
        val host = hostOf(url) ?: return null
        val rule = state.routing.filter { matches(it, host) }.maxByOrNull { it.host.length } ?: return null
        return state.space(rule.spaceId)
    }

    /**
     * Where a brand new tab belongs and which context id it must be created with.
     * The middleware calls this before the tab reaches BrowserStore, because a
     * tab's context id cannot change after it is created.
     */
    fun placementFor(
        state: BenState,
        url: String,
        parentId: String?,
        fromExternalApp: Boolean,
    ): Placement {
        val routed = route(state, url)
        val parent = state.tab(parentId)
        val space = when {
            routed != null && (fromExternalApp || parent == null) -> routed
            parent?.spaceId != null -> state.space(parent.spaceId)
            else -> state.activeSpace
        }
        return Placement(space?.id, space?.contextId, routed != null && routed.id != state.activeSpaceId)
    }

    data class Placement(val spaceId: String?, val contextId: String?, val routedAway: Boolean)
}
