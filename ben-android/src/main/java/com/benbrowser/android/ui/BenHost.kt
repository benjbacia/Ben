/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.ui

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.benbrowser.android.R
import com.benbrowser.android.ui.drawer.DrawerCallbacks
import com.benbrowser.android.ui.drawer.TabDrawer
import com.benbrowser.android.ui.glance.GlanceSheet
import com.benbrowser.android.ui.sheets.FolderPickerSheet
import com.benbrowser.android.ui.sheets.SpaceEditorDialog
import com.benbrowser.android.ui.sheets.SpaceMenuSheet
import com.benbrowser.android.ui.sheets.TabMenuHost
import com.benbrowser.android.ui.sheets.TabMenuSheet
import com.benbrowser.android.ui.sheets.TextPromptDialog
import com.benbrowser.core.model.BenState
import com.benbrowser.core.model.LiveSource
import com.benbrowser.core.model.Space
import com.benbrowser.core.model.TabMeta
import com.benbrowser.core.state.BenAction
import com.benbrowser.core.state.BenMessage
import com.benbrowser.core.state.BenStore
import com.benbrowser.core.state.Selectors
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine

/** Ben's state as Compose state. */
@Composable
fun BenStore.collectState(): BenState {
    var s by remember { mutableStateOf(this.state) }
    DisposableEffect(this) {
        // BenStore can change on Fenix's store thread; hop to the main thread for Compose.
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val stop = observe { next -> if (android.os.Looper.myLooper() == main.looper) s = next else main.post { s = this@collectState.state } }
        onDispose { stop() }
    }
    return s
}

private sealed class Overlay {
    data class TabMenu(val tab: TabMeta) : Overlay()
    data class SpaceMenu(val space: Space) : Overlay()
    data class EditSpace(val space: Space?) : Overlay()
    data class RenameTab(val tab: TabMeta) : Overlay()
    data class PickFolder(val tab: TabMeta) : Overlay()
    data class NewFolder(val spaceId: String?, val tabIds: List<String>) : Overlay()
    data class NewLiveFolder(val spaceId: String) : Overlay()
}

/**
 * The tab drawer with every menu and dialog wired up. Fenix's tab tray is
 * replaced by this (see INTEGRATION.md). [onOpenTab] should select the tab
 * and close the drawer; [onNewTab] opens Fenix's address bar.
 */
@Composable
fun BenTabDrawerHost(
    store: BenStore,
    onOpenTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onShareTab: (TabMeta) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSettings: (() -> Unit)? = null,
    favicon: (@Composable (TabMeta, Int) -> Unit)? = null,
) {
    val state = store.collectState()
    val dark = isSystemInDarkTheme()
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    val dispatch: (BenAction) -> Unit = store::dispatch

    val callbacks = remember(store) {
        object : DrawerCallbacks {
            override fun dispatch(action: BenAction) = store.dispatch(action)
            override fun openTab(tabId: String) = onOpenTab(tabId)
            override fun newTab() = onNewTab()
            override fun showTabMenu(tab: TabMeta) { overlay = Overlay.TabMenu(tab) }
            override fun showSpaceMenu(space: Space) { overlay = Overlay.SpaceMenu(space) }
            override fun createSpace() { overlay = Overlay.EditSpace(null) }
        }
    }

    BenTheme(state.activeSpace?.theme, dark) {
        if (favicon != null) TabDrawer(state, callbacks, dark, modifier, favicon) else TabDrawer(state, callbacks, dark, modifier)

        when (val o = overlay) {
            null -> Unit
            is Overlay.TabMenu -> TabMenuSheet(
                state,
                state.tab(o.tab.id) ?: o.tab,
                object : TabMenuHost {
                    override fun dispatch(action: BenAction) = store.dispatch(action)
                    override fun rename(tab: TabMeta) { overlay = Overlay.RenameTab(tab) }
                    override fun pickFolder(tab: TabMeta) { overlay = Overlay.PickFolder(tab) }
                    override fun share(tab: TabMeta) = onShareTab(tab)
                    override fun dismiss() { if (overlay is Overlay.TabMenu) overlay = null }
                },
            )
            is Overlay.SpaceMenu -> SpaceMenuSheet(
                state, o.space,
                onEdit = { overlay = Overlay.EditSpace(o.space) },
                onNewFolder = { overlay = Overlay.NewFolder(o.space.id, emptyList()) },
                onNewLiveFolder = { overlay = Overlay.NewLiveFolder(o.space.id) },
                onOpenSettings = onOpenSettings?.let { open -> { overlay = null; open() } },
                dispatch = dispatch,
                dismiss = { if (overlay is Overlay.SpaceMenu) overlay = null },
            )
            is Overlay.EditSpace -> SpaceEditorDialog(
                existing = o.space,
                onDone = { name, icon, ownContainer, theme ->
                    val sp = o.space
                    if (sp == null) {
                        dispatch(BenAction.CreateSpace(name, icon, theme, ownContainer))
                    } else {
                        dispatch(BenAction.RenameSpace(sp.id, name))
                        dispatch(BenAction.SetSpaceIcon(sp.id, icon))
                        dispatch(BenAction.SetSpaceTheme(sp.id, theme))
                        if (ownContainer && sp.contextId == null) dispatch(BenAction.SetSpaceContainer(sp.id, "ben-space-${sp.id}"))
                    }
                    overlay = null
                },
                onDismiss = { overlay = null },
            )
            is Overlay.RenameTab -> TextPromptDialog(
                title = stringResource(R.string.ben_rename_tab),
                initial = o.tab.customTitle ?: o.tab.title,
                label = stringResource(R.string.ben_tab_title),
                allowEmpty = true,
                onDone = { dispatch(BenAction.RenameTab(o.tab.id, it)); overlay = null },
                onDismiss = { overlay = null },
            )
            is Overlay.PickFolder -> FolderPickerSheet(
                state, o.tab, dispatch,
                onNewFolder = { overlay = Overlay.NewFolder(o.tab.spaceId, listOf(o.tab.id)) },
                dismiss = { if (overlay is Overlay.PickFolder) overlay = null },
            )
            is Overlay.NewFolder -> TextPromptDialog(
                title = stringResource(R.string.ben_new_folder),
                initial = "",
                label = stringResource(R.string.ben_folder_name),
                onDone = { dispatch(BenAction.CreateFolder(it, o.spaceId, tabIds = o.tabIds)); overlay = null },
                onDismiss = { overlay = null },
            )
            is Overlay.NewLiveFolder -> TextPromptDialog(
                title = stringResource(R.string.ben_new_live_folder),
                initial = "",
                label = stringResource(R.string.ben_live_folder_source),
                onDone = { input ->
                    val t = input.trim()
                    val source = if (t.startsWith("@")) LiveSource.GitHub(t.removePrefix("@")) else LiveSource.Rss(if (t.contains("://")) t else "https://$t")
                    val name = if (source is LiveSource.GitHub) "GitHub" else (com.benbrowser.core.state.SpaceRouter.hostOf((source as LiveSource.Rss).feedUrl) ?: "Feed")
                    dispatch(BenAction.CreateLiveFolder(name, source, o.spaceId))
                    overlay = null
                },
                onDismiss = { overlay = null },
            )
        }
    }
}

/**
 * Goes over Fenix's browser screen: shows the Glance for the selected tab.
 * Split view is drawn by [com.benbrowser.android.ui.split.SplitViewLayout] in place of the single engine view.
 */
@Composable
fun BenBrowserOverlay(store: BenStore, browserStore: BrowserStore, engine: Engine) {
    val state = store.collectState()
    val glance = Selectors.glanceFor(state, state.selectedTabId) ?: return
    BenTheme(state.activeSpace?.theme) {
        GlanceSheet(glance, browserStore, engine, store::dispatch)
    }
}

/** Snackbar text for Ben's messages. */
fun BenMessage.text(context: Context): String = when (this) {
    is BenMessage.TabRouted -> context.getString(R.string.ben_msg_routed, spaceName)
    is BenMessage.TabsCleared -> context.resources.getQuantityString(R.plurals.ben_msg_cleared, count, count)
    is BenMessage.EssentialsFull -> context.getString(R.string.ben_msg_essentials_full, max)
    is BenMessage.FolderTooDeep -> context.getString(R.string.ben_msg_folder_depth, max)
    is BenMessage.SplitFull -> context.getString(R.string.ben_msg_split_full, max)
    BenMessage.CannotDeleteLastSpace -> context.getString(R.string.ben_msg_last_space)
    is BenMessage.ImportFinished -> context.getString(R.string.ben_msg_imported, spaces, tabs)
}

/** True when the message deserves an Undo button (Clear). */
val BenMessage.hasUndo: Boolean get() = this is BenMessage.TabsCleared
