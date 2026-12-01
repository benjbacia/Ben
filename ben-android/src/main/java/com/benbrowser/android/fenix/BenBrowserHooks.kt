/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.fenix

import android.content.Context
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import com.benbrowser.android.BenComponents
import com.benbrowser.android.R
import com.benbrowser.android.boosts.BoostEditorSheet
import com.benbrowser.android.glance.GlanceContextMenu
import com.benbrowser.android.ui.BenBrowserOverlay
import com.benbrowser.android.ui.BenTheme
import com.benbrowser.android.ui.collectState
import com.benbrowser.core.boosts.Boost
import com.benbrowser.core.boosts.BoostCodec
import com.benbrowser.core.palette.UiCommand
import com.benbrowser.core.state.SpaceRouter
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.feature.contextmenu.ContextMenuCandidate

/**
 * Hooks on Firefox's browser screen, each called from one line that
 * apply.py adds to BaseBrowserFragment.
 */
object BenBrowserHooks {

    /**
     * Adds Ben's overlay on top of the page: the Glance sheet, Ben's messages,
     * and the Boost editor. It is transparent and lets touches through when
     * nothing is showing.
     */
    fun attach(root: ViewGroup, openNewTab: () -> Unit) {
        val ben = BenComponents.getOrNull() ?: return
        val overlay = ComposeView(root.context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { Overlay(ben, openNewTab) }
        }
        root.addView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Puts "Glance" first in the long-press link menu. */
    fun withGlance(context: Context, candidates: List<ContextMenuCandidate>): List<ContextMenuCandidate> {
        val ben = BenComponents.getOrNull() ?: return candidates
        return listOf(GlanceContextMenu.candidate(ben.store, context.getString(R.string.ben_glance))) + candidates
    }

    @Composable
    private fun Overlay(ben: BenComponents, openNewTab: () -> Unit) {
        val browserStore = ben.browserStoreOrNull() ?: return
        val engine = ben.engine
        Box(Modifier.fillMaxSize()) {
            if (engine != null) BenBrowserOverlay(ben.store, browserStore, engine)
            BenMessages(onOpenAddressBar = openNewTab, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 64.dp))
            BoostEditorHost(ben)
        }
    }

    /** Opens the Boost editor for the current site when the palette asks for it. */
    @Composable
    private fun BoostEditorHost(ben: BenComponents) {
        val context = LocalContext.current
        var editing by remember { mutableStateOf<Boost?>(null) }
        LaunchedEffect(ben) {
            ben.browserRequests.collect { cmd ->
                if (cmd == UiCommand.NEW_BOOST) {
                    val url = ben.browserStoreOrNull()?.state?.selectedTab?.content?.url ?: return@collect
                    val host = SpaceRouter.hostOf(url) ?: return@collect
                    editing = ben.boosts.boosts.value.firstOrNull { it.domain == host }
                        ?: Boost(id = java.util.UUID.randomUUID().toString(), domain = host)
                }
            }
        }
        val boost = editing ?: return
        val state = ben.store.collectState()
        BenTheme(state.activeSpace?.theme) {
            BoostEditorSheet(
                initial = boost,
                onChange = { b ->
                    ben.boosts.upsert(b)
                    ben.boostsFeature?.refresh(b.domain)
                },
                onZap = {
                    ben.browserStoreOrNull()?.state?.selectedTab?.engineState?.engineSession?.let { ben.boostsFeature?.startZap(it) }
                },
                onDelete = {
                    ben.boosts.delete(boost.id)
                    ben.boostsFeature?.refresh(boost.domain)
                },
                onShare = { b -> BenTabTray.share(context, b.domain, BoostCodec.encode(b)) },
                dismiss = { editing = null },
            )
        }
    }
}
