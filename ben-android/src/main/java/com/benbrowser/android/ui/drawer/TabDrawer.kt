/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.ui.drawer

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.benbrowser.android.R
import com.benbrowser.android.ui.LocalSpaceColors
import com.benbrowser.android.ui.spaceColors
import com.benbrowser.core.model.BenState
import com.benbrowser.core.model.Space
import com.benbrowser.core.model.TabMeta
import com.benbrowser.core.state.BenAction
import com.benbrowser.core.state.PinnedNode
import com.benbrowser.core.state.Selectors
import com.benbrowser.core.state.TabRow
import kotlinx.coroutines.flow.distinctUntilChanged

/** What the drawer asks its host to do; most taps become BenActions, the rest need Fenix. */
interface DrawerCallbacks {
    fun dispatch(action: BenAction)
    fun openTab(tabId: String)
    fun newTab()
    fun showTabMenu(tab: TabMeta)
    fun showSpaceMenu(space: Space)
    fun createSpace()
}

/**
 * Zen's sidebar as a phone tab drawer: swipe sideways between spaces; each
 * space shows its Essentials grid, pinned tabs and folders, then today's tabs.
 *
 * [favicon] lets the Fenix integration plug in BrowserIcons; the default draws a letter.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TabDrawer(
    state: BenState,
    callbacks: DrawerCallbacks,
    dark: Boolean,
    modifier: Modifier = Modifier,
    favicon: @Composable (TabMeta, Int) -> Unit = { tab, size -> LetterIcon(tab.displayTitle, size) },
) {
    val spaces = state.spaces
    if (spaces.isEmpty()) return
    val activeIndex = spaces.indexOfFirst { it.id == state.activeSpaceId }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = activeIndex, pageCount = { spaces.size })

    // Swiping settles on a page -> switch space. Switching elsewhere -> follow it.
    LaunchedEffect(pager, spaces) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
            spaces.getOrNull(page)?.let { if (it.id != state.activeSpaceId) callbacks.dispatch(BenAction.SwitchSpace(it.id)) }
        }
    }
    LaunchedEffect(activeIndex) {
        if (pager.currentPage != activeIndex) pager.animateScrollToPage(activeIndex)
    }

    Column(modifier.fillMaxSize()) {
        HorizontalPager(state = pager, modifier = Modifier.weight(1f), key = { spaces[it].id }) { page ->
            val space = spaces[page]
            val colors = spaceColors(space.theme, dark)
            androidx.compose.runtime.CompositionLocalProvider(LocalSpaceColors provides colors) {
                SpacePage(state, space, callbacks, favicon, Modifier.fillMaxSize().background(colors.brush))
            }
        }
        SpaceBar(state, callbacks)
    }
}

@Composable
private fun SpacePage(
    state: BenState,
    space: Space,
    callbacks: DrawerCallbacks,
    favicon: @Composable (TabMeta, Int) -> Unit,
    modifier: Modifier,
) {
    val colors = LocalSpaceColors.current
    val essentials = Selectors.essentials(state, space.id)
    val pinned = Selectors.pinnedTree(state, space.id)
    val rows = Selectors.tabRows(state, space.id)

    LazyColumn(modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(space.icon ?: "", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.width(8.dp))
                Text(space.name, color = colors.onChrome, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = { callbacks.showSpaceMenu(space) }) {
                    Icon(painterResource(R.drawable.ben_ic_more), contentDescription = stringResource(R.string.ben_space_menu), tint = colors.onChrome)
                }
            }
        }
        if (essentials.isNotEmpty()) {
            item(key = "essentials") { EssentialsGrid(essentials, state.selectedTabId, callbacks, favicon) }
        }
        pinnedItems(pinned, state.selectedTabId, callbacks, favicon)
        item(key = "divider") {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(Modifier.weight(1f), color = colors.onChrome.copy(alpha = 0.2f))
                if (rows.isNotEmpty()) {
                    TextButton(onClick = { callbacks.dispatch(BenAction.ClearSpace(space.id)) }) {
                        Text(stringResource(R.string.ben_clear), color = colors.onChrome.copy(alpha = 0.7f))
                    }
                }
            }
        }
        item(key = "new-tab") {
            DrawerRow(onClick = callbacks::newTab, onLongClick = {}) {
                Text("+", color = colors.onChrome, modifier = Modifier.width(28.dp), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.ben_new_tab), color = colors.onChrome.copy(alpha = 0.8f))
            }
        }
        items(rows, key = { row -> if (row is TabRow.Single) row.tab.id else (row as TabRow.Split).split.id }) { row ->
            when (row) {
                is TabRow.Single -> TabItem(row.tab, row.tab.id == state.selectedTabId, callbacks, favicon)
                is TabRow.Split -> SplitItem(row, state.selectedTabId, callbacks, favicon)
            }
        }
        item(key = "bottom-space") { Spacer(Modifier.height(24.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun EssentialsGrid(
    essentials: List<TabMeta>,
    selectedId: String?,
    callbacks: DrawerCallbacks,
    favicon: @Composable (TabMeta, Int) -> Unit,
) {
    val colors = LocalSpaceColors.current
    FlowRow(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 4,
    ) {
        essentials.forEach { tab ->
            val selected = tab.id == selectedId
            Box(
                Modifier
                    .weight(1f)
                    .height(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.onChrome.copy(alpha = if (selected) 0.22f else 0.08f))
                    .then(if (selected) Modifier.border(1.5.dp, colors.accent, RoundedCornerShape(14.dp)) else Modifier)
                    .combinedClickable(onClick = { callbacks.openTab(tab.id) }, onLongClick = { callbacks.showTabMenu(tab) }),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.alpha(if (tab.unloaded) 0.6f else 1f)) { favicon(tab, 28) }
            }
        }
    }
}

private fun LazyListScope.pinnedItems(
    nodes: List<PinnedNode>,
    selectedId: String?,
    callbacks: DrawerCallbacks,
    favicon: @Composable (TabMeta, Int) -> Unit,
    depth: Int = 0,
) {
    for (node in nodes) {
        when (node) {
            is PinnedNode.Tab -> item(key = "p-" + node.tab.id) {
                TabItem(node.tab, node.tab.id == selectedId, callbacks, favicon, indent = depth, pinned = true)
            }
            is PinnedNode.FolderNode -> {
                item(key = "f-" + node.folder.id) {
                    val colors = LocalSpaceColors.current
                    DrawerRow(
                        indent = depth,
                        onClick = { callbacks.dispatch(BenAction.ToggleFolder(node.folder.id)) },
                        onLongClick = { /* folder menu is shown by the host via showSpaceMenu-style sheet */ },
                    ) {
                        Text(if (node.folder.collapsed) "▸" else "▾", color = colors.onChrome, modifier = Modifier.width(20.dp))
                        Text(node.folder.icon ?: if (node.folder.live != null) "📡" else "📁", modifier = Modifier.width(28.dp))
                        Text(node.folder.name, color = colors.onChrome, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        node.folder.liveError?.let { Text("!", color = MaterialTheme.colorScheme.error) }
                    }
                }
                if (!node.folder.collapsed) pinnedItems(node.children, selectedId, callbacks, favicon, depth + 1)
            }
        }
    }
}

@Composable
private fun TabItem(
    tab: TabMeta,
    selected: Boolean,
    callbacks: DrawerCallbacks,
    favicon: @Composable (TabMeta, Int) -> Unit,
    indent: Int = 0,
    pinned: Boolean = false,
) {
    val colors = LocalSpaceColors.current
    DrawerRow(
        indent = indent,
        selected = selected,
        onClick = { callbacks.openTab(tab.id) },
        onLongClick = { callbacks.showTabMenu(tab) },
    ) {
        Box(Modifier.width(28.dp)) { favicon(tab, 20) }
        Text(
            tab.displayTitle,
            color = colors.onChrome.copy(alpha = if (tab.unloaded) 0.55f else 1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (pinned && tab.awayFromPinnedUrl) {
            // Zen shows a "back to pinned page" affordance when a pinned tab wanders off.
            TextButton(onClick = { callbacks.dispatch(BenAction.ResetPinnedTab(tab.id)) }) {
                Text("↺", color = colors.onChrome)
            }
        }
        IconButton(onClick = { callbacks.dispatch(BenAction.CloseTab(tab.id)) }, modifier = Modifier.size(36.dp)) {
            Icon(painterResource(R.drawable.ben_ic_close), contentDescription = stringResource(R.string.ben_close_tab), tint = colors.onChrome.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun SplitItem(
    row: TabRow.Split,
    selectedId: String?,
    callbacks: DrawerCallbacks,
    favicon: @Composable (TabMeta, Int) -> Unit,
) {
    val colors = LocalSpaceColors.current
    val selected = row.tabs.any { it.id == selectedId }
    DrawerRow(
        selected = selected,
        onClick = { callbacks.openTab(row.tabs.firstOrNull { it.id == selectedId }?.id ?: row.tabs.first().id) },
        onLongClick = { callbacks.dispatch(BenAction.Unsplit(row.split.id)) },
    ) {
        Row(Modifier.width(28.dp + 16.dp * (row.tabs.size - 1))) { row.tabs.forEach { Box(Modifier.width(16.dp)) { favicon(it, 16) } } }
        Text(
            row.tabs.joinToString("  |  ") { it.displayTitle },
            color = colors.onChrome,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerRow(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    indent: Int = 0,
    selected: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val colors = LocalSpaceColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.onChrome.copy(alpha = 0.16f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 8.dp + 16.dp * indent, end = 4.dp)
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpaceBar(state: BenState, callbacks: DrawerCallbacks) {
    val colors = LocalSpaceColors.current
    Row(
        Modifier.fillMaxWidth().background(colors.end).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(state.spaces, key = { it.id }) { space ->
                val active = space.id == state.activeSpaceId
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (active) colors.onChrome.copy(alpha = 0.2f) else Color.Transparent)
                        .combinedClickable(
                            onClick = { callbacks.dispatch(BenAction.SwitchSpace(space.id)) },
                            onLongClick = { callbacks.showSpaceMenu(space) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(space.icon ?: space.name.take(1).uppercase(), color = colors.onChrome)
                }
            }
        }
        IconButton(onClick = callbacks::createSpace) {
            Icon(painterResource(R.drawable.ben_ic_add), contentDescription = stringResource(R.string.ben_create_space), tint = colors.onChrome)
        }
    }
}

@Composable
fun LetterIcon(title: String, sizeDp: Int) {
    val colors = LocalSpaceColors.current
    Box(
        Modifier.size(sizeDp.dp).clip(RoundedCornerShape((sizeDp / 4).dp)).background(colors.accent.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(title.trim().take(1).uppercase(), color = colors.onChrome, style = MaterialTheme.typography.labelMedium)
    }
}
