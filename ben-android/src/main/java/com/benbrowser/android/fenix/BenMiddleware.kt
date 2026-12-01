/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.fenix

import com.benbrowser.core.state.BenAction
import com.benbrowser.core.state.BenStore
import com.benbrowser.core.state.BrowserTab
import com.benbrowser.core.state.SpaceRouter
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.RestoreCompleteAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.SessionState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store

/**
 * Keeps Ben's state in step with Fenix's BrowserStore.
 *
 * Add it to the middleware list where Fenix builds its BrowserStore
 * (Core.kt, `BrowserStore(middleware = listOf(...))`). Before a new tab reaches
 * the store it picks the tab's space and, when that space has its own
 * container, sets the tab's context id: a tab's cookie jar cannot change later.
 */
class BenMiddleware(
    private val benStore: () -> BenStore,
    private val onStoreSeen: (BrowserStore) -> Unit = {},
) : Middleware<BrowserState, BrowserAction> {

    /**
     * False until Fenix has restored its saved tabs. Before that, BrowserStore
     * holds only part of the session, and reconciling against it would make Ben
     * re-create pinned tabs that are about to be restored (duplicates).
     */
    @Volatile private var restored = false

    override fun invoke(
        store: Store<BrowserState, BrowserAction>,
        next: (BrowserAction) -> Unit,
        action: BrowserAction,
    ) {
        (store as? BrowserStore)?.let(onStoreSeen)
        val ben = benStore()
        when (action) {
            is TabListAction.AddTabAction -> {
                val placed = place(ben, action.tab)
                next(if (placed === action.tab) action else action.copy(tab = placed))
                ben.dispatch(added(placed, action.select))
            }
            is TabListAction.AddMultipleTabsAction -> {
                val placed = action.tabs.map { place(ben, it) }
                next(action.copy(tabs = placed))
                placed.forEach { ben.dispatch(added(it, select = false)) }
            }
            is TabListAction.RemoveTabAction -> {
                next(action)
                ben.dispatch(BenAction.TabsRemoved(listOf(action.tabId)))
                syncSelection(store, ben)
            }
            is TabListAction.RemoveTabsAction -> {
                next(action)
                ben.dispatch(BenAction.TabsRemoved(action.tabIds))
                syncSelection(store, ben)
            }
            is TabListAction.SelectTabAction -> {
                next(action)
                ben.dispatch(BenAction.TabSelected(action.tabId))
            }
            is ContentAction.UpdateUrlAction -> {
                next(action)
                ben.dispatch(BenAction.TabUrlChanged(action.sessionId, action.url))
            }
            is ContentAction.UpdateTitleAction -> {
                next(action)
                ben.dispatch(BenAction.TabTitleChanged(action.sessionId, action.title))
            }
            is RestoreCompleteAction -> {
                next(action)
                restored = true
                ben.dispatch(BenAction.Reconcile(browserTabs(store.state), store.state.selectedTabId))
            }
            is TabListAction.RestoreAction -> {
                next(action)
                restored = true
                ben.dispatch(BenAction.Reconcile(browserTabs(store.state), store.state.selectedTabId))
            }
            is TabListAction -> {
                // Remove-all, moves and anything new: re-sync the whole list (only once restored).
                next(action)
                if (restored) ben.dispatch(BenAction.Reconcile(browserTabs(store.state), store.state.selectedTabId))
            }
            else -> next(action)
        }
    }

    private fun place(ben: BenStore, tab: TabSessionState): TabSessionState {
        if (tab.content.private || tab.contextId != null) return tab
        if (ben.state.tab(tab.id) != null) return tab // created by Ben with its context already set
        val placement = SpaceRouter.placementFor(
            ben.state,
            tab.content.url,
            tab.parentId,
            fromExternalApp = tab.source is SessionState.Source.External,
        )
        return if (placement.contextId != null) tab.copy(contextId = placement.contextId) else tab
    }

    private fun added(tab: TabSessionState, select: Boolean) = BenAction.TabAdded(
        id = tab.id,
        url = tab.content.url,
        title = tab.content.title,
        contextId = tab.contextId,
        parentId = tab.parentId,
        select = select,
        fromExternalApp = tab.source is SessionState.Source.External,
        private = tab.content.private,
    )

    private fun syncSelection(store: Store<BrowserState, BrowserAction>, ben: BenStore) {
        val selected = store.state.selectedTabId ?: return
        if (ben.state.selectedTabId != selected) ben.dispatch(BenAction.TabSelected(selected))
    }

    companion object {
        fun browserTabs(state: BrowserState): List<BrowserTab> = state.tabs.map {
            BrowserTab(it.id, it.content.url, it.content.title, it.contextId, it.content.private)
        }
    }
}
