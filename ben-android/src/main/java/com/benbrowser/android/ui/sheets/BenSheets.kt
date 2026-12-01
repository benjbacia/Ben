/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.benbrowser.android.R
import com.benbrowser.android.ui.BenSlider
import com.benbrowser.android.ui.toColor
import com.benbrowser.core.model.BenState
import com.benbrowser.core.model.Space
import com.benbrowser.core.model.SpaceTheme
import com.benbrowser.core.model.TabKind
import com.benbrowser.core.model.TabMeta
import com.benbrowser.core.state.BenAction
import com.benbrowser.core.theme.Colors
import com.benbrowser.core.theme.Gradients
import com.benbrowser.core.theme.Harmony
import com.benbrowser.core.theme.Hsl

/** Things a tab menu can do that need Fenix rather than Ben's state. */
interface TabMenuHost {
    fun dispatch(action: BenAction)
    fun rename(tab: TabMeta)
    fun pickFolder(tab: TabMeta)
    fun share(tab: TabMeta)
    fun dismiss()
}

/** Long-press menu for a tab: Zen's tab context menu, as a bottom sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabMenuSheet(state: BenState, tab: TabMeta, host: TabMenuHost) {
    ModalBottomSheet(onDismissRequest = host::dismiss) {
        Column(Modifier.padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Text(tab.displayTitle, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp), maxLines = 1)
            fun act(a: BenAction) { host.dispatch(a); host.dismiss() }
            when (tab.kind) {
                TabKind.NORMAL -> {
                    MenuItem(stringResource(R.string.ben_pin_tab)) { act(BenAction.PinTab(tab.id)) }
                    MenuItem(stringResource(R.string.ben_add_to_essentials)) { act(BenAction.AddToEssentials(tab.id)) }
                }
                TabKind.PINNED -> {
                    MenuItem(stringResource(R.string.ben_unpin_tab)) { act(BenAction.UnpinTab(tab.id)) }
                    MenuItem(stringResource(R.string.ben_add_to_essentials)) { act(BenAction.AddToEssentials(tab.id)) }
                }
                TabKind.ESSENTIAL -> MenuItem(stringResource(R.string.ben_remove_from_essentials)) { act(BenAction.RemoveFromEssentials(tab.id)) }
            }
            if (tab.isPinnedLike) {
                MenuItem(stringResource(R.string.ben_reset_pinned_tab)) { act(BenAction.ResetPinnedTab(tab.id)) }
                MenuItem(stringResource(R.string.ben_replace_pinned_url)) { act(BenAction.ReplacePinnedUrlWithCurrent(tab.id)) }
            }
            MenuItem(stringResource(R.string.ben_rename_tab)) { host.rename(tab) }
            if (tab.kind != TabKind.ESSENTIAL) MenuItem(stringResource(R.string.ben_move_to_folder)) { host.pickFolder(tab) }
            val selected = state.selectedTabId
            if (selected != null && selected != tab.id && tab.kind == TabKind.NORMAL) {
                MenuItem(stringResource(R.string.ben_split_with_current)) { act(BenAction.CreateSplit(listOf(selected, tab.id))) }
            }
            state.splitFor(tab.id)?.let { MenuItem(stringResource(R.string.ben_unsplit)) { act(BenAction.Unsplit(it.id)) } }
            val others = state.spaces.filter { it.id != tab.spaceId }
            if (others.isNotEmpty() && !(tab.kind == TabKind.ESSENTIAL && !state.settings.separateEssentials)) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text(stringResource(R.string.ben_move_to_space), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
                others.forEach { sp -> MenuItem("${sp.icon ?: "•"}  ${sp.name}") { act(BenAction.MoveTabToSpace(tab.id, sp.id)) } }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            MenuItem(stringResource(R.string.ben_share)) { host.share(tab); host.dismiss() }
            MenuItem(stringResource(R.string.ben_close_tab)) { act(BenAction.CloseTab(tab.id)) }
        }
    }
}

@Composable
private fun MenuItem(text: String, onClick: () -> Unit) {
    Text(text, Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp))
}

/** Space actions: Zen's space context menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpaceMenuSheet(
    state: BenState,
    space: Space,
    onEdit: () -> Unit,
    onNewFolder: () -> Unit,
    onNewLiveFolder: () -> Unit,
    dispatch: (BenAction) -> Unit,
    dismiss: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text("${space.icon ?: ""} ${space.name}".trim(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            MenuItem(stringResource(R.string.ben_edit_space)) { onEdit() }
            MenuItem(stringResource(R.string.ben_new_folder)) { onNewFolder() }
            MenuItem(stringResource(R.string.ben_new_live_folder)) { onNewLiveFolder() }
            MenuItem(stringResource(R.string.ben_unload_space)) { dispatch(BenAction.UnloadSpace(space.id)); dismiss() }
            MenuItem(stringResource(R.string.ben_unload_other_spaces)) { dispatch(BenAction.UnloadOtherSpaces(space.id)); dismiss() }
            if (state.spaces.size > 1) MenuItem(stringResource(R.string.ben_delete_space)) { confirmDelete = true }
            if (onOpenSettings != null) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                MenuItem(stringResource(R.string.ben_settings_title)) { onOpenSettings() }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.ben_delete_space_title)) },
            text = { Text(stringResource(R.string.ben_delete_space_body, space.name)) },
            confirmButton = { TextButton(onClick = { dispatch(BenAction.DeleteSpace(space.id)); confirmDelete = false; dismiss() }) { Text(stringResource(R.string.ben_delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/** Create or edit a space: name, emoji, its own cookie jar, and the gradient theme. */
@Composable
fun SpaceEditorDialog(existing: Space?, onDone: (name: String, icon: String?, ownContainer: Boolean, theme: SpaceTheme?) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var icon by remember { mutableStateOf(existing?.icon ?: "") }
    var ownContainer by remember { mutableStateOf(existing?.contextId != null) }
    val startHsl = existing?.theme?.primary?.let(Colors::toHsl) ?: Hsl(260.0, 0.6, 0.55)
    var hue by remember { mutableFloatStateOf(startHsl.h.toFloat()) }
    var harmony by remember { mutableStateOf(existing?.theme?.let(Gradients::detectHarmony) ?: Harmony.ANALOGOUS) }
    var opacity by remember { mutableFloatStateOf((existing?.theme?.opacity ?: 0.5).toFloat()) }
    var noTheme by remember { mutableStateOf(existing != null && existing.theme == null) }

    val theme = if (noTheme) null else Gradients.harmonize(Colors.fromHsl(startHsl.copy(h = hue.toDouble())), harmony, opacity.toDouble())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing == null) R.string.ben_create_space else R.string.ben_edit_space)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.ben_space_name)) }, singleLine = true)
                OutlinedTextField(value = icon, onValueChange = { icon = it.take(4) }, label = { Text(stringResource(R.string.ben_space_icon)) }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.ben_own_container))
                        Text(stringResource(R.string.ben_own_container_hint), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = ownContainer, onCheckedChange = { ownContainer = it }, enabled = existing == null || existing.contextId == null)
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.ben_theme), Modifier.weight(1f))
                    Switch(checked = !noTheme, onCheckedChange = { noTheme = !it })
                }
                if (!noTheme && theme != null) {
                    // Preview of the gradient.
                    Box(
                        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp))
                            .background(Brush.horizontalGradient(theme.colors.map { it.rgb.toColor() }.ifEmpty { listOf(androidx.compose.ui.graphics.Color.Gray, androidx.compose.ui.graphics.Color.Gray) }.let { if (it.size == 1) it + it else it })),
                    )
                    BenSlider(value = hue, onValueChange = { hue = it }, valueRange = 0f..359f)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(Harmony.FLOATING, Harmony.COMPLEMENTARY, Harmony.ANALOGOUS, Harmony.TRIADIC).forEach { h ->
                            FilterChip(selected = harmony == h, onClick = { harmony = h }, label = { Text(harmonyLabel(h)) })
                        }
                    }
                    Text(stringResource(R.string.ben_theme_strength), style = MaterialTheme.typography.bodySmall)
                    BenSlider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.1f..1f)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        theme.colors.forEach { c ->
                            Box(Modifier.size(24.dp).clip(CircleShape).background(c.rgb.toColor()).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(name, icon.ifBlank { null }, ownContainer, theme) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.ben_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun harmonyLabel(h: Harmony): String = stringResource(
    when (h) {
        Harmony.COMPLEMENTARY -> R.string.ben_harmony_complementary
        Harmony.ANALOGOUS -> R.string.ben_harmony_analogous
        Harmony.TRIADIC -> R.string.ben_harmony_triadic
        else -> R.string.ben_harmony_single
    },
)

/** One text field: rename a tab, name a folder, enter a feed URL. */
@Composable
fun TextPromptDialog(title: String, initial: String, label: String, onDone: (String) -> Unit, onDismiss: () -> Unit, allowEmpty: Boolean = false) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onDone(text) }, enabled = allowEmpty || text.isNotBlank()) { Text(stringResource(R.string.ben_done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** Pick a folder for a tab (or "No folder"). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderPickerSheet(state: BenState, tab: TabMeta, dispatch: (BenAction) -> Unit, onNewFolder: () -> Unit, dismiss: () -> Unit) {
    val spaceId = tab.spaceId ?: state.activeSpaceId
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            MenuItem(stringResource(R.string.ben_no_folder)) { dispatch(BenAction.MoveTabToFolder(tab.id, null)); dismiss() }
            state.folders.filter { it.spaceId == spaceId && it.live == null }.forEach { f ->
                val depth = com.benbrowser.core.state.Selectors.folderDepth(state, f.id) - 1
                Row(Modifier.fillMaxWidth().clickable { dispatch(BenAction.MoveTabToFolder(tab.id, f.id)); dismiss() }.padding(start = 24.dp + 16.dp * depth, top = 14.dp, bottom = 14.dp)) {
                    Text(f.icon ?: "📁"); Spacer(Modifier.width(8.dp)); Text(f.name)
                }
            }
            MenuItem(stringResource(R.string.ben_new_folder)) { onNewFolder() }
        }
    }
}
