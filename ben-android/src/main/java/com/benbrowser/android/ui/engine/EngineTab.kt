/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.ui.engine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.lib.state.ext.observeAsComposableState

/**
 * Shows one tab's page in Compose. Fenix renders only the selected tab; Glance
 * and split view need extra tabs on screen at once, so each pane gets its own
 * EngineView bound to that tab's engine session.
 */
@Composable
fun EngineTab(tabId: String, browserStore: BrowserStore, engine: Engine, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val session by browserStore.observeAsComposableState { it.findTab(tabId)?.engineState?.engineSession }
    val view = remember(tabId) { engine.createView(context) }

    // A tab has no engine session until something asks for one.
    LaunchedEffect(tabId, session) {
        if (session == null) browserStore.dispatch(EngineAction.CreateEngineSessionAction(tabId))
    }
    DisposableEffect(view) {
        onDispose { view.release() }
    }
    AndroidView(
        factory = { view.asView() },
        modifier = modifier,
        update = { session?.let(view::render) },
    )
}
