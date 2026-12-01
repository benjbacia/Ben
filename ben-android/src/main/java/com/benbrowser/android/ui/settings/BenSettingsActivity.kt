/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.ui.settings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.benbrowser.android.BenComponents
import com.benbrowser.android.R
import com.benbrowser.android.importer.ImportFromZenScreen
import com.benbrowser.android.ui.BenTheme
import com.benbrowser.android.ui.collectState

/** Ben's own settings, opened from the space menu or the command palette. */
class BenSettingsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ben = BenComponents.getOrNull() ?: run { finish(); return }
        val startPage = intent?.getStringExtra(EXTRA_PAGE) ?: PAGE_SETTINGS
        val isTablet = resources.configuration.smallestScreenWidthDp >= 600
        setContent {
            val state = ben.store.collectState()
            var page by remember { mutableStateOf(startPage) }
            BenTheme(state.activeSpace?.theme, isSystemInDarkTheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { if (page == PAGE_SETTINGS) finish() else page = PAGE_SETTINGS }) { Text("←") }
                            Text(
                                stringResource(
                                    when (page) {
                                        PAGE_IMPORT -> R.string.ben_import_title
                                        PAGE_BOOSTS -> R.string.ben_boosts
                                        else -> R.string.ben_settings_title
                                    },
                                ),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        if (page != PAGE_SETTINGS) BackHandler { page = PAGE_SETTINGS }
                        when (page) {
                            PAGE_IMPORT -> ImportFromZenScreen(dispatch = ben.store::dispatch, onClose = { page = PAGE_SETTINGS })
                            PAGE_BOOSTS -> BoostsList(ben)
                            else -> BenSettingsScreen(
                                state = state,
                                dispatch = ben.store::dispatch,
                                isTablet = isTablet,
                                onImportFromZen = { page = PAGE_IMPORT },
                                onOpenBoosts = { page = PAGE_BOOSTS },
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_PAGE = "page"
        const val PAGE_SETTINGS = "settings"
        const val PAGE_IMPORT = "import"
        const val PAGE_BOOSTS = "boosts"
    }
}

/** Every saved Boost, with a way to delete it. Boosts are edited from the page they belong to. */
@Composable
private fun BoostsList(ben: BenComponents) {
    val boosts by ben.boosts.boosts.collectAsState()
    if (boosts.isEmpty()) {
        Text(stringResource(R.string.ben_boosts_empty), Modifier.padding(24.dp))
        return
    }
    LazyColumn(Modifier.padding(horizontal = 16.dp)) {
        items(boosts, key = { it.id }) { b ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(b.domain)
                    Text(
                        stringResource(if (b.enabled) R.string.ben_boost_on else R.string.ben_boost_off) +
                            if (b.zapped.isNotEmpty()) " · " + stringResource(R.string.ben_boost_zapped, b.zapped.size) else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(onClick = { ben.boosts.delete(b.id); ben.boostsFeature?.refresh(b.domain) }) { Text(stringResource(R.string.ben_delete)) }
            }
        }
    }
}
