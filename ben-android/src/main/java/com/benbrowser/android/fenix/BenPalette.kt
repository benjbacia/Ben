/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.fenix

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.benbrowser.android.BenComponents
import com.benbrowser.android.R
import com.benbrowser.android.littleben.LittleBen
import com.benbrowser.android.palette.PaletteSuggestionProvider
import com.benbrowser.android.ui.settings.BenSettingsActivity
import com.benbrowser.core.palette.UiCommand
import com.benbrowser.core.state.BenAction
import com.benbrowser.core.state.Selectors
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.createTab
import mozilla.components.concept.awesomebar.AwesomeBar
import mozilla.components.concept.engine.EngineSession.LoadUrlFlags

/**
 * The command palette in Firefox's address bar. apply.py adds [provider] to
 * Fenix's suggestion providers. Ben's own actions dispatch straight to Ben;
 * browser actions are carried out here with Android Components.
 */
object BenPalette {

    @Volatile private var cached: PaletteSuggestionProvider? = null

    fun provider(ben: BenComponents): AwesomeBar.SuggestionProvider =
        cached ?: PaletteSuggestionProvider(ben, onUiCommand = { run(ben, it) }).also { cached = it }

    private fun run(ben: BenComponents, cmd: UiCommand) {
        val context = ben.appContext
        val store = ben.browserStoreOrNull()
        val tab = store?.state?.selectedTab
        when (cmd) {
            UiCommand.COPY_URL -> tab?.let {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("URL", it.content.url))
            }
            UiCommand.SHARE -> tab?.let { BenTabTray.share(context, it.content.title, it.content.url) }
            UiCommand.RELOAD -> tab?.let { store.dispatch(EngineAction.ReloadAction(it.id)) }
            UiCommand.RELOAD_BYPASS_CACHE -> tab?.let {
                store.dispatch(EngineAction.ReloadAction(it.id, LoadUrlFlags.select(LoadUrlFlags.BYPASS_CACHE)))
            }
            UiCommand.DUPLICATE_TAB -> tab?.let {
                store.dispatch(TabListAction.AddTabAction(createTab(url = it.content.url, parentId = it.id, contextId = it.contextId), select = true))
            }
            UiCommand.OPEN_PRIVATE_TAB -> store?.dispatch(TabListAction.AddTabAction(createTab(url = "about:privatebrowsing", private = true), select = true))
            UiCommand.NEXT_TAB, UiCommand.PREVIOUS_TAB -> {
                val space = ben.store.state.activeSpaceId ?: return
                val order = Selectors.cycleOrder(ben.store.state, space)
                val i = order.indexOfFirst { it.id == tab?.id }
                if (order.isNotEmpty()) {
                    val step = if (cmd == UiCommand.NEXT_TAB) 1 else -1
                    val next = order[((if (i < 0) 0 else i + step) + order.size) % order.size]
                    store?.dispatch(TabListAction.SelectTabAction(next.id))
                }
            }
            UiCommand.NEW_LITTLE_WINDOW -> context.startActivity(LittleBen.intent(context))
            UiCommand.OPEN_SETTINGS, UiCommand.OPEN_SPACE_ROUTING -> openSettings(context, BenSettingsActivity.PAGE_SETTINGS)
            UiCommand.IMPORT_FROM_ZEN -> openSettings(context, BenSettingsActivity.PAGE_IMPORT)
            UiCommand.NEW_BOOST -> ben.browserRequests.tryEmit(cmd)
            UiCommand.NEW_SPACE_DIALOG -> ben.store.dispatch(BenAction.CreateSpace(context.getString(R.string.ben_new_space_name, ben.store.state.spaces.size + 1)))
            UiCommand.NEW_FOLDER_DIALOG -> ben.store.dispatch(BenAction.CreateFolder(context.getString(R.string.ben_new_folder)))
            UiCommand.NEW_SPLIT_PICKER -> {
                // Pair the current tab with the most recent other tab in the space.
                val state = ben.store.state
                val current = state.selectedTabId ?: return
                val other = state.activeSpaceId?.let { sp -> Selectors.normalTabs(state, sp).filter { it.id != current }.maxByOrNull { it.lastAccess } }
                if (other != null) ben.store.dispatch(BenAction.CreateSplit(listOf(current, other.id)))
            }
            else -> Toast.makeText(context, R.string.ben_not_available, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSettings(context: Context, page: String) {
        context.startActivity(
            Intent(context, BenSettingsActivity::class.java)
                .putExtra(BenSettingsActivity.EXTRA_PAGE, page)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
