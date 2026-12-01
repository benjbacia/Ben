/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.ui.glance

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.benbrowser.android.R
import com.benbrowser.android.ui.engine.EngineTab
import com.benbrowser.core.model.TabMeta
import com.benbrowser.core.state.BenAction
import kotlinx.coroutines.launch
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import kotlin.math.roundToInt

/**
 * Zen's Glance on a phone: a link preview that slides up over the page.
 * Drag down (or Back) to close, drag up or tap Open to make it a real tab,
 * tap Split to pair it with the page underneath.
 */
@Composable
fun GlanceSheet(
    glance: TabMeta,
    browserStore: BrowserStore,
    engine: Engine,
    dispatch: (BenAction) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val offset = remember(glance.id) { Animatable(0f) }

    BackHandler { dispatch(BenAction.CloseGlance(glance.id)) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetHeight = maxHeight * 0.88f
        val closeThreshold = with(density) { 160.dp.toPx() }
        val expandThreshold = with(density) { -96.dp.toPx() }

        // Dimmed page behind; tapping it closes the Glance.
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                .clickable { dispatch(BenAction.CloseGlance(glance.id)) },
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetHeight)
                .offset { IntOffset(0, offset.value.roundToInt().coerceAtLeast(-200)) }
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
            tonalElevation = 6.dp,
        ) {
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta -> scope.launch { offset.snapTo(offset.value + delta) } },
                            onDragStopped = {
                                when {
                                    offset.value > closeThreshold -> dispatch(BenAction.CloseGlance(glance.id))
                                    offset.value < expandThreshold -> dispatch(BenAction.ExpandGlance(glance.id))
                                    else -> scope.launch { offset.animateTo(0f) }
                                }
                            },
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { dispatch(BenAction.CloseGlance(glance.id)) }) { Text(stringResource(R.string.ben_close)) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outline))
                        Text(
                            glance.displayTitle,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    TextButton(onClick = { dispatch(BenAction.GlanceToSplit(glance.id)) }) { Text(stringResource(R.string.ben_split)) }
                    TextButton(onClick = { dispatch(BenAction.ExpandGlance(glance.id)) }) { Text(stringResource(R.string.ben_open)) }
                }
                EngineTab(glance.id, browserStore, engine, Modifier.fillMaxSize())
            }
        }
    }
}
