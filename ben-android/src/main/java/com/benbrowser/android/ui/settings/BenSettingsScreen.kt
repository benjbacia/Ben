/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.benbrowser.android.R
import com.benbrowser.core.model.AdBlockLevel
import com.benbrowser.core.model.BenSettings
import com.benbrowser.core.model.BenState
import com.benbrowser.core.state.BenAction

/** Ben's settings: Zen's own settings that make sense on Android, plus space routing. */
@Composable
fun BenSettingsScreen(
    state: BenState,
    dispatch: (BenAction) -> Unit,
    isTablet: Boolean,
    onImportFromZen: () -> Unit,
    onOpenBoosts: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = state.settings
    fun update(f: (BenSettings) -> BenSettings) = dispatch(BenAction.UpdateSettings(f(s)))

    LazyColumn(modifier.padding(horizontal = 16.dp)) {
        item { Header(stringResource(R.string.ben_settings_adblock)) }
        item {
            Column(Modifier.padding(vertical = 8.dp)) {
                listOf(
                    AdBlockLevel.STANDARD to (R.string.ben_adblock_standard to R.string.ben_adblock_standard_hint),
                    AdBlockLevel.STRICT to (R.string.ben_adblock_strict to R.string.ben_adblock_strict_hint),
                    AdBlockLevel.OFF to (R.string.ben_adblock_off to R.string.ben_adblock_off_hint),
                ).forEach { (level, text) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { update { it.copy(adBlocking = level) } }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = s.adBlocking == level, onClick = { update { it.copy(adBlocking = level) } })
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(text.first))
                            Text(stringResource(text.second), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text(stringResource(R.string.ben_adblock_per_site), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
        }
        item {
            Toggle(stringResource(R.string.ben_setting_hide_banners), stringResource(R.string.ben_setting_hide_banners_hint), s.hideSubscriptionBanners) { v ->
                update { it.copy(hideSubscriptionBanners = v) }
            }
        }

        item { Header(stringResource(R.string.ben_settings_tabs)) }
        item { Toggle(stringResource(R.string.ben_setting_compact), stringResource(R.string.ben_setting_compact_hint), s.compactMode) { v -> update { it.copy(compactMode = v) } } }
        item { Toggle(stringResource(R.string.ben_setting_newtab_urlbar), null, s.newTabOpensAddressBar) { v -> update { it.copy(newTabOpensAddressBar = v) } } }
        item { Toggle(stringResource(R.string.ben_setting_separate_essentials), stringResource(R.string.ben_setting_separate_essentials_hint), s.separateEssentials) { v -> update { it.copy(separateEssentials = v) } } }
        item { Toggle(stringResource(R.string.ben_setting_wrap_spaces), null, s.wrapAroundSpaces) { v -> update { it.copy(wrapAroundSpaces = v) } } }
        item { Toggle(stringResource(R.string.ben_setting_empty_space_newtab), null, s.openNewTabWhenSpaceEmpty) { v -> update { it.copy(openNewTabWhenSpaceEmpty = v) } } }
        if (isTablet) {
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.ben_setting_split_panes), Modifier.weight(1f))
                    listOf(2, 3, 4).forEach { n ->
                        TextButton(onClick = { update { it.copy(maxSplitPanes = n) } }) {
                            Text(if (s.maxSplitPanes == n) "[$n]" else "$n")
                        }
                    }
                }
            }
        }

        item { Header(stringResource(R.string.ben_settings_routing)) }
        item { Text(stringResource(R.string.ben_routing_hint), style = MaterialTheme.typography.bodySmall) }
        items(state.routing, key = { it.id }) { rule ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(rule.host)
                    Text("→ " + (state.space(rule.spaceId)?.name ?: "?"), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { dispatch(BenAction.RemoveRoutingRule(rule.id)) }) { Text(stringResource(R.string.ben_remove)) }
            }
        }
        item { AddRoutingRule(state, dispatch) }

        item { Header(stringResource(R.string.ben_settings_more)) }
        item { Link(stringResource(R.string.ben_boosts)) { onOpenBoosts() } }
        item { Link(stringResource(R.string.ben_import_title)) { onImportFromZen() } }
    }
}

@Composable
private fun AddRoutingRule(state: BenState, dispatch: (BenAction) -> Unit) {
    var host by remember { mutableStateOf("") }
    var spaceId by remember { mutableStateOf(state.activeSpaceId) }
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(vertical = 8.dp)) {
        OutlinedTextField(value = host, onValueChange = { host = it }, singleLine = true, label = { Text(stringResource(R.string.ben_routing_site)) }, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { open = true }) { Text("→ " + (state.space(spaceId)?.name ?: "")) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                state.spaces.forEach { sp -> DropdownMenuItem(text = { Text(sp.name) }, onClick = { spaceId = sp.id; open = false }) }
            }
            TextButton(
                enabled = host.isNotBlank() && spaceId != null,
                onClick = { spaceId?.let { dispatch(BenAction.AddRoutingRule(host, it)) }; host = "" },
            ) { Text(stringResource(R.string.ben_add)) }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp))
    HorizontalDivider()
}

@Composable
private fun Toggle(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Link(title: String, onClick: () -> Unit) {
    Text(title, Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 16.dp))
}
