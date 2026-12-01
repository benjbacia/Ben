/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.fenix

import com.benbrowser.core.state.BenEffect
import com.benbrowser.core.state.BenEffectHandler
import com.benbrowser.core.state.BenMessage
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore

/** One-off UI events Ben asks for: open the address bar, show a message. */
sealed class BenUiEvent {
    object OpenAddressBar : BenUiEvent()
    data class Message(val message: BenMessage) : BenUiEvent()
}

/**
 * Carries out Ben's effects against Fenix's BrowserStore. Tabs Ben creates get
 * the id Ben chose, so Ben's metadata and the real tab line up without guessing.
 */
class FenixEffectHandler(
    private val browserStore: BrowserStore,
) : BenEffectHandler {

    private val _uiEvents = MutableSharedFlow<BenUiEvent>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val uiEvents: SharedFlow<BenUiEvent> = _uiEvents

    override fun handle(effect: BenEffect) {
        when (effect) {
            is BenEffect.AddTab -> {
                val tab = createTab(
                    url = effect.url,
                    id = effect.tabId,
                    parentId = effect.parentId,
                    title = effect.title,
                    contextId = effect.contextId,
                )
                browserStore.dispatch(TabListAction.AddTabAction(tab, select = effect.select))
                if (effect.startLoading) {
                    browserStore.dispatch(EngineAction.LoadUrlAction(effect.tabId, effect.url))
                }
            }
            is BenEffect.SelectTab -> browserStore.dispatch(TabListAction.SelectTabAction(effect.tabId))
            is BenEffect.CloseTabs -> if (effect.tabIds.isNotEmpty()) {
                browserStore.dispatch(TabListAction.RemoveTabsAction(effect.tabIds))
            }
            is BenEffect.UnloadTabs -> effect.tabIds.forEach {
                browserStore.dispatch(EngineAction.SuspendEngineSessionAction(it))
            }
            is BenEffect.LoadUrl -> browserStore.dispatch(EngineAction.LoadUrlAction(effect.tabId, effect.url))
            is BenEffect.OpenAddressBar -> _uiEvents.tryEmit(BenUiEvent.OpenAddressBar)
            is BenEffect.Notify -> _uiEvents.tryEmit(BenUiEvent.Message(effect.message))
        }
    }
}
