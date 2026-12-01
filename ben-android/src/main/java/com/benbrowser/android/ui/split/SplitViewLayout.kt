/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.ui.split

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.benbrowser.android.ui.engine.EngineTab
import com.benbrowser.core.model.SplitLayout
import com.benbrowser.core.model.SplitView
import com.benbrowser.core.state.BenAction
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine

/**
 * Zen's split view. Phones stack two panes; tablets can show up to four in
 * columns, rows or a 2x2 grid. Dragging a divider resizes the panes; tapping a
 * pane focuses it (and Fenix's toolbar follows the focused tab).
 */
@Composable
fun SplitViewLayout(
    split: SplitView,
    focusedTabId: String?,
    browserStore: BrowserStore,
    engine: Engine,
    dispatch: (BenAction) -> Unit,
    onFocus: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        split.layout == SplitLayout.GRID && split.tabIds.size >= 3 -> GridSplit(split, focusedTabId, browserStore, engine, onFocus, modifier)
        else -> LinearSplit(split, split.layout == SplitLayout.SIDE_BY_SIDE, focusedTabId, browserStore, engine, dispatch, onFocus, modifier)
    }
}

@Composable
private fun LinearSplit(
    split: SplitView,
    horizontal: Boolean,
    focusedTabId: String?,
    browserStore: BrowserStore,
    engine: Engine,
    dispatch: (BenAction) -> Unit,
    onFocus: (String) -> Unit,
    modifier: Modifier,
) {
    var weights by remember(split.id, split.tabIds) { mutableStateOf(split.weights) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val totalPx = if (horizontal) constraints.maxWidth.toFloat() else constraints.maxHeight.toFloat()
        val onDividerDrag: (Int, Float) -> Unit = { i, deltaPx ->
            val delta = deltaPx / totalPx
            val sum = weights[i] + weights[i + 1]
            if (sum > 2 * MIN && totalPx > 0f) {
                val a = (weights[i] + delta).coerceIn(MIN, sum - MIN)
                weights = weights.toMutableList().also { it[i] = a; it[i + 1] = sum - a }
            }
        }
        // Modifier.weight only exists inside Row/Column scopes, so each scope builds its own panes.
        val panes: @Composable ((Int) -> Modifier) -> Unit = { paneModifier ->
            split.tabIds.forEachIndexed { i, tabId ->
                Pane(tabId, tabId == focusedTabId, browserStore, engine, onFocus, paneModifier(i))
                if (i < split.tabIds.size - 1) Divider(horizontal, DIVIDER) { onDividerDrag(i, it) }
            }
        }
        if (horizontal) {
            Row(Modifier.fillMaxSize()) { panes { i -> Modifier.weight(weightAt(weights, i, split.tabIds.size)).fillMaxHeight() } }
        } else {
            Column(Modifier.fillMaxSize()) { panes { i -> Modifier.weight(weightAt(weights, i, split.tabIds.size)).fillMaxWidth() } }
        }
    }
    // Save the final sizes once the user lets go of a divider.
    androidx.compose.runtime.LaunchedEffect(weights) {
        kotlinx.coroutines.delay(300)
        if (weights != split.weights) dispatch(BenAction.ResizeSplit(split.id, weights))
    }
}

@Composable
private fun GridSplit(split: SplitView, focusedTabId: String?, browserStore: BrowserStore, engine: Engine, onFocus: (String) -> Unit, modifier: Modifier) {
    val ids = split.tabIds
    Column(modifier.fillMaxSize()) {
        Row(Modifier.weight(1f)) {
            ids.take(2).forEach { Pane(it, it == focusedTabId, browserStore, engine, onFocus, Modifier.weight(1f).fillMaxHeight()) }
        }
        Row(Modifier.weight(1f)) {
            ids.drop(2).forEach { Pane(it, it == focusedTabId, browserStore, engine, onFocus, Modifier.weight(1f).fillMaxHeight()) }
        }
    }
}

@Composable
private fun Pane(tabId: String, focused: Boolean, browserStore: BrowserStore, engine: Engine, onFocus: (String) -> Unit, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .border(if (focused) 2.dp else 0.dp, if (focused) accent else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(8.dp))
            .pointerInput(tabId) {
                // Observe touches without consuming them, so the page still scrolls.
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) onFocus(tabId)
                    }
                }
            },
    ) {
        EngineTab(tabId, browserStore, engine, Modifier.fillMaxSize())
    }
}

@Composable
private fun Divider(horizontal: Boolean, thickness: Dp, onDrag: (Float) -> Unit) {
    val state = rememberDraggableState(onDrag)
    val handle = MaterialTheme.colorScheme.outline
    if (horizontal) {
        Box(Modifier.width(thickness).fillMaxHeight().draggable(state, Orientation.Horizontal)) {
            Box(Modifier.width(3.dp).height(32.dp).align(androidx.compose.ui.Alignment.Center).background(handle, RoundedCornerShape(2.dp)))
        }
    } else {
        Box(Modifier.height(thickness).fillMaxWidth().draggable(state, Orientation.Vertical)) {
            Box(Modifier.height(3.dp).width(32.dp).align(androidx.compose.ui.Alignment.Center).background(handle, RoundedCornerShape(2.dp)))
        }
    }
}

private fun weightAt(weights: List<Double>, i: Int, n: Int): Float = weights.getOrElse(i) { 1.0 / n }.toFloat().coerceAtLeast(0.01f)

private val DIVIDER = 14.dp
private const val MIN = 0.15
