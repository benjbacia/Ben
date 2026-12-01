/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.fenix

import android.content.Context
import android.content.Intent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.benbrowser.android.BenComponents
import com.benbrowser.android.R
import com.benbrowser.android.ui.BenTabDrawerHost
import com.benbrowser.android.ui.hasUndo
import com.benbrowser.android.ui.settings.BenSettingsActivity
import com.benbrowser.android.ui.text
import com.benbrowser.core.state.BenAction

/**
 * Ben's tab drawer in place of Firefox's tab manager. Fenix's
 * TabManagementFragment returns [createView] when [enabled] (apply.py adds
 * that one call), so Firefox's own navigation, back button and toolbar
 * button keep working.
 */
object BenTabTray {

    /** Turn off to get Firefox's own tab manager back. */
    @Volatile var enabled: Boolean = true

    fun createView(
        context: Context,
        openTab: (tabId: String) -> Unit,
        newTab: () -> Unit,
    ): View = ComposeView(context).apply {
        tag = VIEW_TAG
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent { TabTrayContent(openTab, newTab) }
    }

    private const val VIEW_TAG = "ben-tab-tray"

    /** True for the view [createView] made; Fenix's onViewCreated then skips its own setup. */
    fun isBenView(view: View): Boolean = view.tag == VIEW_TAG

    @Composable
    private fun TabTrayContent(openTab: (String) -> Unit, newTab: () -> Unit) {
        val ben = BenComponents.get()
        val context = LocalContext.current
        Box(Modifier.fillMaxSize()) {
            BenTabDrawerHost(
                store = ben.store,
                onOpenTab = openTab,
                onNewTab = newTab,
                onShareTab = { tab -> share(context, tab.displayTitle, tab.url) },
                onOpenSettings = { context.startActivity(Intent(context, BenSettingsActivity::class.java)) },
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            )
            BenMessages(onOpenAddressBar = newTab, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
    }

    fun share(context: Context, title: String, url: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url).putExtra(Intent.EXTRA_SUBJECT, title)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Shows Ben's messages as snackbars (with Undo after Clear) and handles "open the address bar". */
@Composable
fun BenMessages(onOpenAddressBar: () -> Unit, modifier: Modifier = Modifier) {
    val ben = BenComponents.get()
    val context = LocalContext.current
    val host = remember { SnackbarHostState() }
    LaunchedEffect(ben) {
        ben.effects.uiEvents.collect { event ->
            when (event) {
                is BenUiEvent.OpenAddressBar -> onOpenAddressBar()
                is BenUiEvent.Message -> {
                    val result = host.showSnackbar(
                        message = event.message.text(context),
                        actionLabel = if (event.message.hasUndo) context.getString(R.string.ben_undo) else null,
                        withDismissAction = !event.message.hasUndo,
                    )
                    if (result == SnackbarResult.ActionPerformed) ben.store.dispatch(BenAction.UndoClear)
                }
            }
        }
    }
    SnackbarHost(host, modifier)
}
