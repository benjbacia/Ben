/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.state

import com.benbrowser.core.importer.ZenImport
import com.benbrowser.core.model.BenSettings
import com.benbrowser.core.model.BenState
import com.benbrowser.core.model.LiveSource
import com.benbrowser.core.model.SpaceTheme
import com.benbrowser.core.model.SplitLayout

/** A tab as BrowserStore knows it, used to reconcile on startup. */
data class BrowserTab(
    val id: String,
    val url: String,
    val title: String = "",
    val contextId: String? = null,
    val private: Boolean = false,
)

/** One entry fetched by a live folder. */
data class LiveItem(val id: String, val title: String, val url: String)

sealed class BenAction {

    /* ---- Events coming from Fenix's BrowserStore (sent by BenMiddleware) ---- */

    /** Replace everything with state loaded from disk, then reconcile against [browserTabs]. */
    data class Restore(val saved: BenState, val browserTabs: List<BrowserTab>) : BenAction()

    /** Match Ben's tabs with the tabs BrowserStore actually has. */
    data class Reconcile(val browserTabs: List<BrowserTab>, val selectedTabId: String?) : BenAction()

    data class TabAdded(
        val id: String,
        val url: String,
        val title: String = "",
        val contextId: String? = null,
        val parentId: String? = null,
        val select: Boolean = false,
        val fromExternalApp: Boolean = false,
        val private: Boolean = false,
    ) : BenAction()

    data class TabsRemoved(val ids: List<String>) : BenAction()
    data class TabSelected(val id: String) : BenAction()
    data class TabUrlChanged(val id: String, val url: String) : BenAction()
    data class TabTitleChanged(val id: String, val title: String) : BenAction()

    /* ---- Spaces ---- */

    data class EnsureDefaultSpace(val name: String = "Personal", val icon: String? = null) : BenAction()
    data class CreateSpace(
        val name: String,
        val icon: String? = null,
        val theme: SpaceTheme? = null,
        /** Give the space its own cookie jar. */
        val ownContainer: Boolean = false,
        val switchTo: Boolean = true,
    ) : BenAction()
    data class RenameSpace(val id: String, val name: String) : BenAction()
    data class SetSpaceIcon(val id: String, val icon: String?) : BenAction()
    data class SetSpaceTheme(val id: String, val theme: SpaceTheme?) : BenAction()
    data class SetSpaceContainer(val id: String, val contextId: String?) : BenAction()
    data class DeleteSpace(val id: String) : BenAction()
    data class MoveSpace(val id: String, val toIndex: Int) : BenAction()
    data class SwitchSpace(val id: String) : BenAction()
    object NextSpace : BenAction()
    object PreviousSpace : BenAction()
    data class UnloadSpace(val id: String) : BenAction()
    data class UnloadOtherSpaces(val keepId: String) : BenAction()

    /* ---- Tabs ---- */

    data class PinTab(val id: String) : BenAction()
    data class UnpinTab(val id: String) : BenAction()
    data class AddToEssentials(val id: String) : BenAction()
    data class RemoveFromEssentials(val id: String) : BenAction()
    /** Null or blank clears the custom title. */
    data class RenameTab(val id: String, val title: String?) : BenAction()
    data class ResetPinnedTab(val id: String) : BenAction()
    data class ReplacePinnedUrlWithCurrent(val id: String) : BenAction()
    data class MoveTabToSpace(val id: String, val spaceId: String) : BenAction()
    /** Move within its own section (essentials, pinned list or folder, or today's tabs). */
    data class MoveTab(val id: String, val toIndex: Int) : BenAction()
    /** Pinned tabs and Essentials unload; normal tabs close. */
    data class CloseTab(val id: String) : BenAction()
    /** Opens a new tab in the active space (or opens the address bar first, per settings). */
    data class NewTab(val url: String? = null) : BenAction()
    /** Close every unpinned tab in the space; Undo brings them back. */
    data class ClearSpace(val spaceId: String? = null) : BenAction()
    object UndoClear : BenAction()

    /* ---- Folders ---- */

    data class CreateFolder(
        val name: String,
        val spaceId: String? = null,
        val parentId: String? = null,
        val tabIds: List<String> = emptyList(),
        val icon: String? = null,
    ) : BenAction()
    data class CreateLiveFolder(val name: String, val source: LiveSource, val spaceId: String? = null, val refreshMinutes: Int = 30) : BenAction()
    data class RenameFolder(val id: String, val name: String) : BenAction()
    data class SetFolderIcon(val id: String, val icon: String?) : BenAction()
    data class ToggleFolder(val id: String) : BenAction()
    data class SetAllFoldersCollapsed(val collapsed: Boolean, val spaceId: String? = null) : BenAction()
    data class DeleteFolder(val id: String, val closeTabs: Boolean = false) : BenAction()
    data class MoveTabToFolder(val tabId: String, val folderId: String?) : BenAction()
    data class MoveFolder(val id: String, val newParentId: String?) : BenAction()
    data class LiveFolderFetched(val folderId: String, val items: List<LiveItem>, val fetchedAt: Long) : BenAction()
    data class LiveFolderFailed(val folderId: String, val error: String, val at: Long) : BenAction()

    /* ---- Split view ---- */

    data class CreateSplit(val tabIds: List<String>, val layout: SplitLayout = SplitLayout.STACKED) : BenAction()
    data class AddToSplit(val splitId: String, val tabId: String) : BenAction()
    data class RemoveFromSplit(val tabId: String) : BenAction()
    data class Unsplit(val splitId: String) : BenAction()
    data class SetSplitLayout(val splitId: String, val layout: SplitLayout) : BenAction()
    data class ResizeSplit(val splitId: String, val weights: List<Double>) : BenAction()

    /* ---- Glance ---- */

    data class OpenGlance(val url: String, val parentTabId: String) : BenAction()
    data class ExpandGlance(val id: String) : BenAction()
    data class CloseGlance(val id: String) : BenAction()
    data class GlanceToSplit(val id: String) : BenAction()

    /* ---- Space routing ---- */

    data class AddRoutingRule(val host: String, val spaceId: String, val includeSubdomains: Boolean = true) : BenAction()
    data class RemoveRoutingRule(val id: String) : BenAction()

    /* ---- Settings and import ---- */

    data class UpdateSettings(val settings: BenSettings) : BenAction()
    data class ImportZen(val data: ZenImport, val includeNormalTabs: Boolean = false) : BenAction()
}

/** Things the Android layer must do in Fenix after a state change. */
sealed class BenEffect {
    data class AddTab(
        val tabId: String,
        val url: String,
        val contextId: String?,
        val select: Boolean,
        val startLoading: Boolean = true,
        val title: String = "",
        val parentId: String? = null,
    ) : BenEffect()
    data class SelectTab(val tabId: String) : BenEffect()
    data class CloseTabs(val tabIds: List<String>) : BenEffect()
    /** Drop the engine session but keep the tab (BrowserStore's SuspendEngineSessionAction). */
    data class UnloadTabs(val tabIds: List<String>) : BenEffect()
    data class LoadUrl(val tabId: String, val url: String) : BenEffect()
    object OpenAddressBar : BenEffect()
    data class Notify(val message: BenMessage) : BenEffect()
}

/** Short messages for snackbars and toasts; the UI turns them into localized text. */
sealed class BenMessage {
    data class TabRouted(val spaceName: String) : BenMessage()
    data class TabsCleared(val count: Int) : BenMessage()
    data class EssentialsFull(val max: Int) : BenMessage()
    data class FolderTooDeep(val max: Int) : BenMessage()
    data class SplitFull(val max: Int) : BenMessage()
    object CannotDeleteLastSpace : BenMessage()
    data class ImportFinished(val spaces: Int, val tabs: Int) : BenMessage()
}
