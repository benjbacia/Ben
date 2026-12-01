/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.state

import com.benbrowser.core.importer.ZenImport
import com.benbrowser.core.model.BenState
import com.benbrowser.core.model.ClearedTabs
import com.benbrowser.core.model.Folder
import com.benbrowser.core.model.RoutingRule
import com.benbrowser.core.model.Space
import com.benbrowser.core.model.SplitView
import com.benbrowser.core.model.TabKind
import com.benbrowser.core.model.TabMeta
import java.util.UUID

/** The new state plus what Fenix must do to match it. */
data class Reduction(val state: BenState, val effects: List<BenEffect> = emptyList())

/**
 * Pure state transitions for Ben Browser. No Android, no I/O: given a state and
 * an action it returns the next state and a list of effects. Ids and time are
 * injected so tests are deterministic.
 */
class BenReducer(
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    fun reduce(state: BenState, action: BenAction): Reduction = when (action) {
        is BenAction.Restore -> reduce(action.saved.copy(lastCleared = null), BenAction.Reconcile(action.browserTabs, action.saved.selectedTabId))
        is BenAction.Reconcile -> reconcile(state, action)
        is BenAction.TabAdded -> tabAdded(state, action)
        is BenAction.TabsRemoved -> Reduction(removeTabs(state, action.ids.toSet()))
        is BenAction.TabSelected -> Reduction(select(state, action.id))
        is BenAction.TabUrlChanged -> Reduction(updateTab(state, action.id) { it.copy(url = action.url, unloaded = false) })
        is BenAction.TabTitleChanged -> Reduction(updateTab(state, action.id) { it.copy(title = action.title) })

        is BenAction.EnsureDefaultSpace -> ensureDefaultSpace(state, action)
        is BenAction.CreateSpace -> createSpace(state, action)
        is BenAction.RenameSpace -> Reduction(updateSpace(state, action.id) { it.copy(name = action.name.trim().ifEmpty { it.name }) })
        is BenAction.SetSpaceIcon -> Reduction(updateSpace(state, action.id) { it.copy(icon = action.icon?.ifBlank { null }) })
        is BenAction.SetSpaceTheme -> Reduction(updateSpace(state, action.id) { it.copy(theme = action.theme) })
        is BenAction.SetSpaceContainer -> Reduction(updateSpace(state, action.id) { it.copy(contextId = action.contextId) })
        is BenAction.DeleteSpace -> deleteSpace(state, action.id)
        is BenAction.MoveSpace -> Reduction(state.copy(spaces = moveItem(state.spaces, state.spaces.indexOfFirst { it.id == action.id }, action.toIndex)))
        is BenAction.SwitchSpace -> switchSpace(state, action.id)
        is BenAction.NextSpace -> stepSpace(state, +1)
        is BenAction.PreviousSpace -> stepSpace(state, -1)
        is BenAction.UnloadSpace -> unload(state) { it.spaceId == action.id }
        is BenAction.UnloadOtherSpaces -> unload(state) { it.spaceId != null && it.spaceId != action.keepId }

        is BenAction.PinTab -> Reduction(pin(state, action.id))
        is BenAction.UnpinTab -> Reduction(unpin(state, action.id))
        is BenAction.AddToEssentials -> addToEssentials(state, action.id)
        is BenAction.RemoveFromEssentials -> Reduction(
            updateTab(state, action.id) {
                if (it.kind != TabKind.ESSENTIAL) it else it.copy(kind = TabKind.NORMAL, spaceId = it.spaceId ?: state.activeSpaceId, pinnedUrl = null, pinnedTitle = null)
            },
        )
        is BenAction.RenameTab -> Reduction(updateTab(state, action.id) { it.copy(customTitle = action.title?.trim()?.ifEmpty { null }) })
        is BenAction.ResetPinnedTab -> resetPinned(state, action.id)
        is BenAction.ReplacePinnedUrlWithCurrent -> Reduction(
            updateTab(state, action.id) { if (it.isPinnedLike) it.copy(pinnedUrl = it.url, pinnedTitle = it.title) else it },
        )
        is BenAction.MoveTabToSpace -> moveTabToSpace(state, action.id, action.spaceId)
        is BenAction.MoveTab -> Reduction(moveTabInSection(state, action.id, action.toIndex))
        is BenAction.CloseTab -> closeTab(state, action.id)
        is BenAction.NewTab -> newTab(state, action.url)
        is BenAction.ClearSpace -> clearSpace(state, action.spaceId ?: state.activeSpaceId)
        is BenAction.UndoClear -> undoClear(state)

        is BenAction.CreateFolder -> createFolder(state, action)
        is BenAction.CreateLiveFolder -> createLiveFolder(state, action)
        is BenAction.RenameFolder -> Reduction(updateFolder(state, action.id) { it.copy(name = action.name.trim().ifEmpty { it.name }) })
        is BenAction.SetFolderIcon -> Reduction(updateFolder(state, action.id) { it.copy(icon = action.icon) })
        is BenAction.ToggleFolder -> Reduction(updateFolder(state, action.id) { it.copy(collapsed = !it.collapsed) })
        is BenAction.SetAllFoldersCollapsed -> Reduction(
            state.copy(
                folders = state.folders.map {
                    if (action.spaceId == null || it.spaceId == action.spaceId) it.copy(collapsed = action.collapsed) else it
                },
            ),
        )
        is BenAction.DeleteFolder -> deleteFolder(state, action)
        is BenAction.MoveTabToFolder -> moveTabToFolder(state, action.tabId, action.folderId)
        is BenAction.MoveFolder -> moveFolder(state, action.id, action.newParentId)
        is BenAction.LiveFolderFetched -> liveFolderFetched(state, action)
        is BenAction.LiveFolderFailed -> Reduction(updateFolder(state, action.folderId) { it.copy(liveError = action.error, liveLastFetch = action.at) })

        is BenAction.CreateSplit -> createSplit(state, action)
        is BenAction.AddToSplit -> addToSplit(state, action)
        is BenAction.RemoveFromSplit -> Reduction(removeFromSplits(state, setOf(action.tabId)))
        is BenAction.Unsplit -> Reduction(state.copy(splits = state.splits.filterNot { it.id == action.splitId }))
        is BenAction.SetSplitLayout -> Reduction(updateSplit(state, action.splitId) { it.copy(layout = action.layout) })
        is BenAction.ResizeSplit -> Reduction(updateSplit(state, action.splitId) { it.copy(weights = normalizeWeights(action.weights, it.tabIds.size)) })

        is BenAction.OpenGlance -> openGlance(state, action)
        is BenAction.ExpandGlance -> expandGlance(state, action.id)
        is BenAction.CloseGlance -> if (state.tab(action.id)?.glanceParentId != null) Reduction(state, listOf(BenEffect.CloseTabs(listOf(action.id)))) else Reduction(state)
        is BenAction.GlanceToSplit -> glanceToSplit(state, action.id)

        is BenAction.AddRoutingRule -> addRoutingRule(state, action)
        is BenAction.RemoveRoutingRule -> Reduction(state.copy(routing = state.routing.filterNot { it.id == action.id }))

        is BenAction.UpdateSettings -> Reduction(state.copy(settings = action.settings))
        is BenAction.ImportZen -> importZen(state, action.data, action.includeNormalTabs)
    }

    /* ------------------------------------------------------------------ */
    /* Browser events                                                      */
    /* ------------------------------------------------------------------ */

    private fun reconcile(state: BenState, action: BenAction.Reconcile): Reduction {
        var s = ensureSpaceExists(state)
        val live = action.browserTabs.filterNot { it.private }
        val liveIds = live.map { it.id }.toSet()
        // Pinned tabs and Essentials that BrowserStore lost (for example after a
        // crash) are re-created unloaded rather than forgotten.
        val effects = ArrayList<BenEffect>()
        val kept = ArrayList<TabMeta>()
        for (tab in s.tabs) {
            if (tab.id in liveIds) {
                val bt = live.first { it.id == tab.id }
                kept.add(tab.copy(url = bt.url, title = bt.title.ifEmpty { tab.title }, contextId = bt.contextId))
            } else if (tab.isPinnedLike && tab.glanceParentId == null) {
                val url = tab.pinnedUrl ?: tab.url
                effects.add(BenEffect.AddTab(tab.id, url, tab.contextId, select = false, startLoading = false, title = tab.pinnedTitle ?: tab.title))
                kept.add(tab.copy(url = url, unloaded = true))
            }
        }
        val known = kept.map { it.id }.toSet()
        for (bt in live) {
            if (bt.id !in known) {
                kept.add(TabMeta(id = bt.id, spaceId = s.activeSpaceId, url = bt.url, title = bt.title, contextId = bt.contextId, lastAccess = now()))
            }
        }
        val validTabIds = kept.map { it.id }.toSet()
        s = s.copy(
            tabs = kept,
            splits = s.splits.map { sv -> sv.copy(tabIds = sv.tabIds.filter { it in validTabIds }) }
                .filter { it.tabIds.size >= 2 }
                .map { it.copy(weights = normalizeWeights(it.weights.take(it.tabIds.size), it.tabIds.size)) },
            folders = s.folders.filter { s.space(it.spaceId) != null },
        )
        s = if (action.selectedTabId != null && s.tab(action.selectedTabId) != null) select(s, action.selectedTabId) else s.copy(selectedTabId = null)
        return Reduction(s, effects)
    }

    private fun tabAdded(state: BenState, a: BenAction.TabAdded): Reduction {
        if (a.private) return Reduction(state)
        val existing = state.tab(a.id)
        if (existing != null) {
            // Ben created this tab itself (glance, import, undo); just refresh it.
            var s = updateTab(state, a.id) { it.copy(url = a.url, title = a.title.ifEmpty { it.title }, contextId = a.contextId) }
            if (a.select) s = select(s, a.id)
            return Reduction(s)
        }
        var s = ensureSpaceExists(state)
        val placement = SpaceRouter.placementFor(s, a.url, a.parentId, a.fromExternalApp)
        val meta = TabMeta(
            id = a.id,
            spaceId = placement.spaceId,
            url = a.url,
            title = a.title,
            contextId = a.contextId,
            lastAccess = now(),
        )
        val parentIndex = s.tabs.indexOfFirst { it.id == a.parentId && it.kind == TabKind.NORMAL }
        val tabs = s.tabs.toMutableList()
        if (parentIndex >= 0) tabs.add(parentIndex + 1, meta) else tabs.add(meta)
        s = s.copy(tabs = tabs)
        val effects = ArrayList<BenEffect>()
        if (placement.routedAway && s.settings.announceRouting) {
            s.space(placement.spaceId)?.let { effects.add(BenEffect.Notify(BenMessage.TabRouted(it.name))) }
        }
        if (a.select) s = select(s, a.id)
        return Reduction(s, effects)
    }

    private fun removeTabs(state: BenState, ids: Set<String>): BenState {
        if (ids.isEmpty()) return state
        // Closing a tab also closes the Glance floating over it.
        val glances = state.tabs.filter { it.glanceParentId in ids }.map { it.id }
        val all = ids + glances
        var s = state.copy(
            tabs = state.tabs.filterNot { it.id in all },
            selectedTabId = state.selectedTabId?.takeUnless { it in all },
            lastSelectedBySpace = state.lastSelectedBySpace.filterValues { it !in all },
        )
        s = removeFromSplits(s, all)
        return s
    }

    private fun select(state: BenState, id: String): BenState {
        val tab = state.tab(id) ?: return state
        val sharedEssential = tab.kind == TabKind.ESSENTIAL && (tab.spaceId == null || !state.settings.separateEssentials)
        val space = if (!sharedEssential && tab.spaceId != null) tab.spaceId else state.activeSpaceId
        val remember = if (tab.glanceParentId == null && space != null) state.lastSelectedBySpace + (space to id) else state.lastSelectedBySpace
        return state.copy(
            selectedTabId = id,
            activeSpaceId = space,
            lastSelectedBySpace = remember,
            tabs = state.tabs.map { if (it.id == id) it.copy(unloaded = false, lastAccess = now()) else it },
        )
    }

    /* ------------------------------------------------------------------ */
    /* Spaces                                                              */
    /* ------------------------------------------------------------------ */

    private fun ensureSpaceExists(state: BenState): BenState =
        if (state.spaces.isNotEmpty()) {
            if (state.activeSpace == null) state.copy(activeSpaceId = state.spaces.first().id) else state
        } else {
            val space = Space(id = newId(), name = "Personal")
            state.copy(
                spaces = listOf(space),
                activeSpaceId = space.id,
                tabs = state.tabs.map { if (it.spaceId == null && it.kind != TabKind.ESSENTIAL) it.copy(spaceId = space.id) else it },
            )
        }

    private fun ensureDefaultSpace(state: BenState, a: BenAction.EnsureDefaultSpace): Reduction {
        if (state.spaces.isNotEmpty()) return Reduction(ensureSpaceExists(state))
        val space = Space(id = newId(), name = a.name, icon = a.icon)
        return Reduction(
            state.copy(
                spaces = listOf(space),
                activeSpaceId = space.id,
                tabs = state.tabs.map { if (it.spaceId == null && it.kind != TabKind.ESSENTIAL) it.copy(spaceId = space.id) else it },
            ),
        )
    }

    private fun createSpace(state: BenState, a: BenAction.CreateSpace): Reduction {
        val id = newId()
        val space = Space(
            id = id,
            name = a.name.trim().ifEmpty { "Space ${state.spaces.size + 1}" },
            icon = a.icon,
            theme = a.theme,
            contextId = if (a.ownContainer) "ben-space-$id" else null,
        )
        val s = state.copy(spaces = state.spaces + space)
        return if (a.switchTo) switchSpace(s, id) else Reduction(s)
    }

    private fun deleteSpace(state: BenState, id: String): Reduction {
        if (state.space(id) == null) return Reduction(state)
        if (state.spaces.size <= 1) return Reduction(state, listOf(BenEffect.Notify(BenMessage.CannotDeleteLastSpace)))
        val doomed = state.tabs.filter { it.spaceId == id }.map { it.id }
        val index = state.spaces.indexOfFirst { it.id == id }
        val remaining = state.spaces.filterNot { it.id == id }
        var s = state.copy(
            spaces = remaining,
            folders = state.folders.filterNot { it.spaceId == id },
            routing = state.routing.filterNot { it.spaceId == id },
            lastSelectedBySpace = state.lastSelectedBySpace - id,
        )
        s = removeTabs(s, doomed.toSet())
        val effects = mutableListOf<BenEffect>()
        if (doomed.isNotEmpty()) effects.add(BenEffect.CloseTabs(doomed))
        if (state.activeSpaceId == id) {
            val next = remaining[(index - 1).coerceAtLeast(0).coerceAtMost(remaining.size - 1)]
            val r = switchSpace(s, next.id)
            return Reduction(r.state, effects + r.effects)
        }
        return Reduction(s, effects)
    }

    private fun switchSpace(state: BenState, id: String): Reduction {
        if (state.space(id) == null) return Reduction(state)
        val remembered = state.lastSelectedBySpace[id]?.let { state.tab(it) }?.takeIf { it.spaceId == id || it.kind == TabKind.ESSENTIAL }
        val target = remembered
            ?: Selectors.normalTabs(state, id).maxByOrNull { it.lastAccess }
            ?: Selectors.pinnedTabs(state, id).firstOrNull { !it.unloaded }
        val s = state.copy(activeSpaceId = id)
        if (target == null) {
            val effects = if (s.settings.openNewTabWhenSpaceEmpty) newTab(s, null).effects else emptyList()
            return Reduction(s.copy(selectedTabId = null), effects)
        }
        return Reduction(select(s, target.id), listOf(BenEffect.SelectTab(target.id)))
    }

    private fun stepSpace(state: BenState, step: Int): Reduction {
        if (state.spaces.size < 2) return Reduction(state)
        val i = state.spaces.indexOfFirst { it.id == state.activeSpaceId }.coerceAtLeast(0)
        var j = i + step
        if (j < 0 || j >= state.spaces.size) {
            if (!state.settings.wrapAroundSpaces) return Reduction(state)
            j = (j + state.spaces.size) % state.spaces.size
        }
        return switchSpace(state, state.spaces[j].id)
    }

    private fun unload(state: BenState, which: (TabMeta) -> Boolean): Reduction {
        val ids = state.tabs.filter { which(it) && !it.unloaded && it.id != state.selectedTabId }.map { it.id }
        if (ids.isEmpty()) return Reduction(state)
        return Reduction(
            state.copy(tabs = state.tabs.map { if (it.id in ids) it.copy(unloaded = true) else it }),
            listOf(BenEffect.UnloadTabs(ids)),
        )
    }

    /* ------------------------------------------------------------------ */
    /* Tabs                                                                */
    /* ------------------------------------------------------------------ */

    private fun pin(state: BenState, id: String): BenState {
        val tab = state.tab(id) ?: return state
        if (tab.kind != TabKind.NORMAL || tab.glanceParentId != null) return state
        val pinned = tab.copy(kind = TabKind.PINNED, pinnedUrl = tab.url, pinnedTitle = tab.title)
        // New pins go to the end of the pinned list, as in Zen.
        return removeFromSplits(state.copy(tabs = state.tabs.filterNot { it.id == id } + pinned), setOf(id))
    }

    private fun unpin(state: BenState, id: String): BenState = updateTab(state, id) {
        if (it.kind == TabKind.NORMAL) it
        else it.copy(kind = TabKind.NORMAL, folderId = null, pinnedUrl = null, pinnedTitle = null, spaceId = it.spaceId ?: state.activeSpaceId)
    }

    private fun addToEssentials(state: BenState, id: String): Reduction {
        val tab = state.tab(id) ?: return Reduction(state)
        if (tab.kind == TabKind.ESSENTIAL || tab.glanceParentId != null) return Reduction(state)
        val space = tab.spaceId ?: state.activeSpaceId
        if (Selectors.essentials(state, space).size >= state.settings.maxEssentials) {
            return Reduction(state, listOf(BenEffect.Notify(BenMessage.EssentialsFull(state.settings.maxEssentials))))
        }
        val essential = tab.copy(
            kind = TabKind.ESSENTIAL,
            spaceId = if (state.settings.separateEssentials) space else null,
            folderId = null,
            pinnedUrl = tab.pinnedUrl ?: tab.url,
            pinnedTitle = tab.pinnedTitle ?: tab.title,
        )
        val s = state.copy(tabs = state.tabs.filterNot { it.id == id } + essential)
        return Reduction(removeFromSplits(s, setOf(id)))
    }

    private fun resetPinned(state: BenState, id: String): Reduction {
        val tab = state.tab(id) ?: return Reduction(state)
        val url = tab.pinnedUrl ?: return Reduction(state)
        if (!tab.isPinnedLike) return Reduction(state)
        return Reduction(updateTab(state, id) { it.copy(url = url) }, listOf(BenEffect.LoadUrl(id, url)))
    }

    private fun moveTabToSpace(state: BenState, id: String, spaceId: String): Reduction {
        val tab = state.tab(id) ?: return Reduction(state)
        val target = state.space(spaceId) ?: return Reduction(state)
        if (tab.spaceId == spaceId) return Reduction(state)
        if (tab.kind == TabKind.ESSENTIAL && !state.settings.separateEssentials) return Reduction(state)
        val base = removeFromSplits(state, setOf(id))
        if (tab.contextId == target.contextId) {
            val moved = tab.copy(spaceId = spaceId, folderId = null)
            var s = base.copy(tabs = base.tabs.filterNot { it.id == id } + moved)
            if (s.selectedTabId == id) s = s.copy(activeSpaceId = spaceId, lastSelectedBySpace = s.lastSelectedBySpace + (spaceId to id))
            return Reduction(s)
        }
        // A tab cannot change cookie jar, so Zen re-creates it in the target
        // space's container. We do the same.
        val newTabId = newId()
        val replacement = tab.copy(id = newTabId, spaceId = spaceId, folderId = null, contextId = target.contextId, unloaded = true)
        val s = base.copy(
            tabs = base.tabs.filterNot { it.id == id } + replacement,
            selectedTabId = base.selectedTabId?.takeUnless { it == id },
        )
        return Reduction(
            s,
            listOf(
                BenEffect.AddTab(newTabId, tab.url, target.contextId, select = false, startLoading = false, title = tab.title),
                BenEffect.CloseTabs(listOf(id)),
            ),
        )
    }

    /** The tabs that share a section of the drawer with [tab], in order. */
    private fun sectionOf(state: BenState, tab: TabMeta): List<TabMeta> = when (tab.kind) {
        TabKind.ESSENTIAL -> Selectors.essentials(state, tab.spaceId ?: state.activeSpaceId)
        TabKind.PINNED -> state.tabs.filter { it.kind == TabKind.PINNED && it.spaceId == tab.spaceId && it.folderId == tab.folderId }
        TabKind.NORMAL -> state.tabs.filter { it.kind == TabKind.NORMAL && it.spaceId == tab.spaceId && it.glanceParentId == null }
    }

    private fun moveTabInSection(state: BenState, id: String, toIndex: Int): BenState {
        val tab = state.tab(id) ?: return state
        val section = sectionOf(state, tab)
        val from = section.indexOfFirst { it.id == id }
        val to = toIndex.coerceIn(0, section.size - 1)
        if (from < 0 || from == to) return state
        val reordered = moveItem(section, from, to)
        // Write the section back into the same global slots it occupied.
        val slots = state.tabs.withIndex().filter { (_, t) -> section.any { it.id == t.id } }.map { it.index }
        val tabs = state.tabs.toMutableList()
        slots.forEachIndexed { i, slot -> tabs[slot] = reordered[i] }
        return state.copy(tabs = tabs)
    }

    private fun closeTab(state: BenState, id: String): Reduction {
        val tab = state.tab(id) ?: return Reduction(state)
        if (tab.glanceParentId != null || !tab.isPinnedLike) {
            return Reduction(state, listOf(BenEffect.CloseTabs(listOf(id))))
        }
        // Pinned tabs and Essentials stay in the drawer, unloaded.
        var s = updateTab(state, id) { it.copy(unloaded = true) }
        val effects = mutableListOf<BenEffect>()
        if (state.selectedTabId == id) {
            val space = state.activeSpaceId
            val next = space?.let { sp ->
                Selectors.normalTabs(s, sp).maxByOrNull { it.lastAccess }
                    ?: Selectors.pinnedTabs(s, sp).firstOrNull { !it.unloaded && it.id != id }
            }
            if (next != null) {
                s = select(s, next.id)
                effects.add(BenEffect.SelectTab(next.id))
            } else {
                s = s.copy(selectedTabId = null)
            }
        }
        effects.add(BenEffect.UnloadTabs(listOf(id)))
        return Reduction(s, effects)
    }

    private fun newTab(state: BenState, url: String?): Reduction {
        if (url == null && state.settings.newTabOpensAddressBar) {
            return Reduction(state, listOf(BenEffect.OpenAddressBar))
        }
        val s = ensureSpaceExists(state)
        val id = newId()
        val space = s.activeSpace
        val meta = TabMeta(id = id, spaceId = space?.id, url = url ?: "about:blank", contextId = space?.contextId, lastAccess = now())
        val next = select(s.copy(tabs = s.tabs + meta), id)
        return Reduction(next, listOf(BenEffect.AddTab(id, meta.url, meta.contextId, select = true)))
    }

    private fun clearSpace(state: BenState, spaceId: String?): Reduction {
        if (spaceId == null) return Reduction(state)
        val doomed = Selectors.normalTabs(state, spaceId)
        if (doomed.isEmpty()) return Reduction(state)
        val s = state.copy(lastCleared = ClearedTabs(spaceId, doomed))
        return Reduction(
            s,
            listOf(
                BenEffect.CloseTabs(doomed.map { it.id }),
                BenEffect.Notify(BenMessage.TabsCleared(doomed.size)),
            ),
        )
    }

    private fun undoClear(state: BenState): Reduction {
        val cleared = state.lastCleared ?: return Reduction(state)
        if (state.space(cleared.spaceId) == null) return Reduction(state.copy(lastCleared = null))
        val effects = ArrayList<BenEffect>()
        val restored = cleared.tabs.map { old ->
            val id = newId()
            effects.add(BenEffect.AddTab(id, old.url, old.contextId, select = false, startLoading = false, title = old.title))
            old.copy(id = id, unloaded = true)
        }
        return Reduction(state.copy(tabs = state.tabs + restored, lastCleared = null), effects)
    }

    /* ------------------------------------------------------------------ */
    /* Folders                                                             */
    /* ------------------------------------------------------------------ */

    private fun createFolder(state: BenState, a: BenAction.CreateFolder): Reduction {
        val parent = state.folder(a.parentId)
        val spaceId = parent?.spaceId ?: a.spaceId ?: state.activeSpaceId ?: return Reduction(state)
        if (Selectors.folderDepth(state, a.parentId) + 1 > state.settings.maxSubfolders) {
            return Reduction(state, listOf(BenEffect.Notify(BenMessage.FolderTooDeep(state.settings.maxSubfolders))))
        }
        val folder = Folder(id = newId(), spaceId = spaceId, name = a.name.trim().ifEmpty { "New Folder" }, parentId = parent?.id, icon = a.icon)
        var s = state.copy(folders = state.folders + folder)
        for (tabId in a.tabIds) s = placeInFolder(s, tabId, folder)
        return Reduction(s)
    }

    private fun createLiveFolder(state: BenState, a: BenAction.CreateLiveFolder): Reduction {
        val spaceId = a.spaceId ?: state.activeSpaceId ?: return Reduction(state)
        val folder = Folder(id = newId(), spaceId = spaceId, name = a.name, live = a.source, liveRefreshMinutes = a.refreshMinutes.coerceAtLeast(5))
        return Reduction(state.copy(folders = state.folders + folder))
    }

    private fun placeInFolder(state: BenState, tabId: String, folder: Folder): BenState {
        val tab = state.tab(tabId) ?: return state
        if (tab.kind == TabKind.ESSENTIAL || tab.glanceParentId != null) return state
        val moved = tab.copy(
            kind = TabKind.PINNED,
            folderId = folder.id,
            spaceId = folder.spaceId,
            pinnedUrl = tab.pinnedUrl ?: tab.url,
            pinnedTitle = tab.pinnedTitle ?: tab.title,
        )
        return removeFromSplits(state.copy(tabs = state.tabs.filterNot { it.id == tabId } + moved), setOf(tabId))
    }

    private fun deleteFolder(state: BenState, a: BenAction.DeleteFolder): Reduction {
        val folder = state.folder(a.id) ?: return Reduction(state)
        val ids = Selectors.descendantFolderIds(state, folder.id) + folder.id
        val inside = state.tabs.filter { it.folderId in ids }
        var s = state.copy(folders = state.folders.filterNot { it.id in ids })
        return if (a.closeTabs || folder.live != null) {
            s = removeTabs(s, inside.map { it.id }.toSet())
            Reduction(s, if (inside.isEmpty()) emptyList() else listOf(BenEffect.CloseTabs(inside.map { it.id })))
        } else {
            s = s.copy(tabs = s.tabs.map { if (it.folderId in ids) it.copy(folderId = folder.parentId) else it })
            Reduction(s)
        }
    }

    private fun moveTabToFolder(state: BenState, tabId: String, folderId: String?): Reduction {
        if (folderId == null) {
            return Reduction(updateTab(state, tabId) { if (it.kind == TabKind.PINNED) it.copy(folderId = null) else it })
        }
        val folder = state.folder(folderId) ?: return Reduction(state)
        if (folder.live != null) return Reduction(state)
        val tab = state.tab(tabId) ?: return Reduction(state)
        if (tab.spaceId != folder.spaceId && tab.contextId != state.space(folder.spaceId)?.contextId) {
            // Different cookie jar: move it to the space first (re-creates the tab).
            val moved = moveTabToSpace(state, tabId, folder.spaceId)
            val newTab = moved.state.tabs.last()
            return Reduction(placeInFolder(moved.state, newTab.id, folder), moved.effects)
        }
        return Reduction(placeInFolder(state, tabId, folder))
    }

    private fun moveFolder(state: BenState, id: String, newParentId: String?): Reduction {
        val folder = state.folder(id) ?: return Reduction(state)
        if (newParentId == id || newParentId in Selectors.descendantFolderIds(state, id)) return Reduction(state)
        val parent = state.folder(newParentId)
        if (newParentId != null && parent == null) return Reduction(state)
        if (parent != null && parent.spaceId != folder.spaceId) return Reduction(state)
        val newDepth = Selectors.folderDepth(state, newParentId) + 1 + Selectors.subtreeHeight(state, id)
        if (newDepth > state.settings.maxSubfolders) {
            return Reduction(state, listOf(BenEffect.Notify(BenMessage.FolderTooDeep(state.settings.maxSubfolders))))
        }
        return Reduction(updateFolder(state, id) { it.copy(parentId = newParentId) })
    }

    private fun liveFolderFetched(state: BenState, a: BenAction.LiveFolderFetched): Reduction {
        val folder = state.folder(a.folderId) ?: return Reduction(state)
        val limit = (folder.live as? com.benbrowser.core.model.LiveSource.Rss)?.itemLimit ?: Int.MAX_VALUE
        val items = a.items.distinctBy { it.url }.take(limit)
        val current = state.tabs.filter { it.folderId == folder.id }
        val wantedUrls = items.map { it.url }.toSet()
        val gone = current.filter { (it.pinnedUrl ?: it.url) !in wantedUrls }
        val haveUrls = current.map { it.pinnedUrl ?: it.url }.toSet()
        val effects = ArrayList<BenEffect>()
        val added = items.filter { it.url !in haveUrls }.map { item ->
            val id = newId()
            val ctx = state.space(folder.spaceId)?.contextId
            effects.add(BenEffect.AddTab(id, item.url, ctx, select = false, startLoading = false, title = item.title))
            TabMeta(id = id, spaceId = folder.spaceId, kind = TabKind.PINNED, folderId = folder.id, pinnedUrl = item.url, pinnedTitle = item.title, url = item.url, title = item.title, contextId = ctx, unloaded = true)
        }
        if (gone.isNotEmpty()) effects.add(0, BenEffect.CloseTabs(gone.map { it.id }))
        var s = removeTabs(state, gone.map { it.id }.toSet())
        s = s.copy(tabs = s.tabs + added)
        s = updateFolder(s, folder.id) { it.copy(liveLastFetch = a.fetchedAt, liveError = null) }
        return Reduction(s, effects)
    }

    /* ------------------------------------------------------------------ */
    /* Split view                                                          */
    /* ------------------------------------------------------------------ */

    private fun createSplit(state: BenState, a: BenAction.CreateSplit): Reduction {
        val ids = a.tabIds.distinct().filter { id -> state.tab(id)?.let { it.glanceParentId == null } == true }
        if (ids.size < 2) return Reduction(state)
        if (ids.size > state.settings.maxSplitPanes) {
            return Reduction(state, listOf(BenEffect.Notify(BenMessage.SplitFull(state.settings.maxSplitPanes))))
        }
        var s = removeFromSplits(state, ids.toSet())
        val split = SplitView(id = newId(), tabIds = ids, layout = a.layout)
        s = s.copy(splits = s.splits + split)
        val effects = ArrayList<BenEffect>()
        if (s.selectedTabId !in ids) {
            s = select(s, ids.first())
            effects.add(BenEffect.SelectTab(ids.first()))
        }
        return Reduction(s, effects)
    }

    private fun addToSplit(state: BenState, a: BenAction.AddToSplit): Reduction {
        val split = state.splits.firstOrNull { it.id == a.splitId } ?: return Reduction(state)
        if (a.tabId in split.tabIds || state.tab(a.tabId) == null) return Reduction(state)
        if (split.tabIds.size >= state.settings.maxSplitPanes) {
            return Reduction(state, listOf(BenEffect.Notify(BenMessage.SplitFull(state.settings.maxSplitPanes))))
        }
        val s = removeFromSplits(state, setOf(a.tabId))
        return Reduction(
            updateSplit(s, a.splitId) {
                val ids = it.tabIds + a.tabId
                it.copy(tabIds = ids, weights = List(ids.size) { 1.0 / ids.size })
            },
        )
    }

    private fun removeFromSplits(state: BenState, ids: Set<String>): BenState {
        if (state.splits.none { sv -> sv.tabIds.any { it in ids } }) return state
        val splits = state.splits.mapNotNull { sv ->
            val keep = sv.tabIds.indices.filter { sv.tabIds[it] !in ids }
            when {
                keep.size == sv.tabIds.size -> sv
                keep.size < 2 -> null
                else -> sv.copy(
                    tabIds = keep.map { sv.tabIds[it] },
                    weights = normalizeWeights(keep.map { sv.weights.getOrElse(it) { 1.0 } }, keep.size),
                )
            }
        }
        return state.copy(splits = splits)
    }

    private fun normalizeWeights(weights: List<Double>, count: Int): List<Double> {
        if (count <= 0) return emptyList()
        val minPane = 0.15
        val raw = List(count) { i -> weights.getOrNull(i)?.takeIf { it.isFinite() && it > 0 } ?: 1.0 }
        val total = raw.sum()
        var w = raw.map { it / total }
        // Keep every pane at least 15% so nothing collapses to an unreachable sliver.
        if (w.any { it < minPane } && minPane * count < 1.0) {
            val small = w.count { it < minPane }
            val bigTotal = w.filter { it >= minPane }.sum()
            val spare = 1.0 - minPane * small
            w = w.map { if (it < minPane) minPane else it / bigTotal * spare }
        }
        return w
    }

    /* ------------------------------------------------------------------ */
    /* Glance                                                              */
    /* ------------------------------------------------------------------ */

    private fun openGlance(state: BenState, a: BenAction.OpenGlance): Reduction {
        val parent = state.tab(a.parentTabId) ?: return Reduction(state)
        if (parent.glanceParentId != null) {
            // A link inside a Glance opens in that Glance's parent instead of nesting.
            return openGlance(state, a.copy(parentTabId = parent.glanceParentId))
        }
        val effects = ArrayList<BenEffect>()
        Selectors.glanceFor(state, parent.id)?.let { effects.add(BenEffect.CloseTabs(listOf(it.id))) }
        val id = newId()
        val glance = TabMeta(
            id = id,
            spaceId = parent.spaceId ?: state.activeSpaceId,
            url = a.url,
            contextId = parent.contextId,
            glanceParentId = parent.id,
            lastAccess = now(),
        )
        effects.add(BenEffect.AddTab(id, a.url, parent.contextId, select = false, parentId = parent.id))
        return Reduction(state.copy(tabs = state.tabs + glance), effects)
    }

    private fun expandGlance(state: BenState, id: String): Reduction {
        val glance = state.tab(id) ?: return Reduction(state)
        val parentId = glance.glanceParentId ?: return Reduction(state)
        val expanded = glance.copy(glanceParentId = null, kind = TabKind.NORMAL)
        val tabs = state.tabs.filterNot { it.id == id }.toMutableList()
        val parentIndex = tabs.indexOfFirst { it.id == parentId && it.kind == TabKind.NORMAL }
        if (parentIndex >= 0) tabs.add(parentIndex + 1, expanded) else tabs.add(expanded)
        val s = select(state.copy(tabs = tabs), id)
        return Reduction(s, listOf(BenEffect.SelectTab(id)))
    }

    private fun glanceToSplit(state: BenState, id: String): Reduction {
        val glance = state.tab(id) ?: return Reduction(state)
        val parentId = glance.glanceParentId ?: return Reduction(state)
        if (state.tab(parentId) == null) return Reduction(state)
        val expanded = expandGlance(state, id)
        val s = expanded.state
        val existing = s.splitFor(parentId)
        val split = if (existing != null && existing.tabIds.size < s.settings.maxSplitPanes) {
            addToSplit(s, BenAction.AddToSplit(existing.id, id))
        } else {
            createSplit(s, BenAction.CreateSplit(listOf(parentId, id)))
        }
        return Reduction(split.state, expanded.effects + split.effects)
    }

    /* ------------------------------------------------------------------ */
    /* Routing and import                                                  */
    /* ------------------------------------------------------------------ */

    private fun addRoutingRule(state: BenState, a: BenAction.AddRoutingRule): Reduction {
        val host = SpaceRouter.normalizeHost(a.host)
        if (host.isEmpty() || state.space(a.spaceId) == null) return Reduction(state)
        val rule = RoutingRule(id = newId(), host = host, spaceId = a.spaceId, includeSubdomains = a.includeSubdomains)
        // One rule per host: a new rule for the same host replaces the old one.
        return Reduction(state.copy(routing = state.routing.filterNot { it.host == host } + rule))
    }

    private fun importZen(state: BenState, data: ZenImport, includeNormalTabs: Boolean): Reduction {
        var s = state
        val effects = ArrayList<BenEffect>()
        val spaceIdMap = HashMap<String, String>()
        for (zs in data.spaces) {
            val existing = s.spaces.firstOrNull { it.id == zs.uuid }
            if (existing != null) {
                spaceIdMap[zs.uuid] = existing.id
            } else {
                val space = Space(
                    id = zs.uuid,
                    name = zs.name,
                    icon = zs.icon,
                    theme = zs.theme,
                    contextId = zs.containerId?.takeIf { it > 0 }?.let { "zen-container-$it" },
                )
                s = s.copy(spaces = s.spaces + space)
                spaceIdMap[zs.uuid] = space.id
            }
        }
        if (s.activeSpace == null) s = s.copy(activeSpaceId = s.spaces.firstOrNull()?.id)
        val fallbackSpace = s.activeSpaceId

        val folderIdMap = HashMap<String, String>()
        // Parents first so depth checks and parent links resolve.
        val ordered = data.folders.sortedBy { f -> generateSequence(f) { c -> data.folders.firstOrNull { it.id == c.parentId } }.count() }
        for (zf in ordered) {
            val spaceId = zf.spaceUuid?.let { spaceIdMap[it] } ?: fallbackSpace ?: continue
            val folder = Folder(
                id = newId(),
                spaceId = spaceId,
                name = zf.name,
                parentId = zf.parentId?.let { folderIdMap[it] },
                collapsed = zf.collapsed,
            )
            folderIdMap[zf.id] = folder.id
            s = s.copy(folders = s.folders + folder)
        }

        val tabIdMap = HashMap<String, String>()
        var imported = 0
        for (zt in data.tabs) {
            if (zt.kind == TabKind.NORMAL && !includeNormalTabs) continue
            if (zt.url.isBlank()) continue
            val spaceId = zt.spaceUuid?.let { spaceIdMap[it] }
            val effectiveSpace = when {
                zt.kind == TabKind.ESSENTIAL && !s.settings.separateEssentials -> null
                else -> spaceId ?: fallbackSpace
            }
            val ctx = s.space(effectiveSpace ?: fallbackSpace)?.contextId
            val id = newId()
            tabIdMap[zt.syncId ?: id] = id
            val folderId = zt.folderId?.let { folderIdMap[it] }
            val meta = TabMeta(
                id = id,
                spaceId = effectiveSpace,
                kind = if (folderId != null && zt.kind == TabKind.NORMAL) TabKind.PINNED else zt.kind,
                folderId = if (zt.kind == TabKind.ESSENTIAL) null else folderId,
                pinnedUrl = if (zt.kind != TabKind.NORMAL || folderId != null) (zt.pinnedUrl ?: zt.url) else null,
                pinnedTitle = zt.pinnedTitle,
                customTitle = zt.customTitle,
                url = zt.url,
                title = zt.title,
                contextId = ctx,
                unloaded = true,
            )
            s = s.copy(tabs = s.tabs + meta)
            effects.add(BenEffect.AddTab(id, zt.url, ctx, select = false, startLoading = false, title = zt.title))
            imported++
        }
        for (zsv in data.splits) {
            val ids = zsv.tabSyncIds.mapNotNull { tabIdMap[it] }.distinct()
            if (ids.size >= 2 && ids.size <= s.settings.maxSplitPanes) {
                s = s.copy(splits = s.splits + SplitView(id = newId(), tabIds = ids, layout = zsv.layout))
            }
        }
        effects.add(BenEffect.Notify(BenMessage.ImportFinished(data.spaces.size, imported)))
        return Reduction(s, effects)
    }

    /* ------------------------------------------------------------------ */
    /* Helpers                                                             */
    /* ------------------------------------------------------------------ */

    private fun updateTab(state: BenState, id: String, f: (TabMeta) -> TabMeta): BenState =
        if (state.tab(id) == null) state else state.copy(tabs = state.tabs.map { if (it.id == id) f(it) else it })

    private fun updateSpace(state: BenState, id: String, f: (Space) -> Space): BenState =
        state.copy(spaces = state.spaces.map { if (it.id == id) f(it) else it })

    private fun updateFolder(state: BenState, id: String, f: (Folder) -> Folder): BenState =
        state.copy(folders = state.folders.map { if (it.id == id) f(it) else it })

    private fun updateSplit(state: BenState, id: String, f: (SplitView) -> SplitView): BenState =
        state.copy(splits = state.splits.map { if (it.id == id) f(it) else it })

    private fun <T> moveItem(list: List<T>, from: Int, to: Int): List<T> {
        if (from < 0 || from >= list.size) return list
        val m = list.toMutableList()
        val item = m.removeAt(from)
        m.add(to.coerceIn(0, m.size), item)
        return m
    }
}
