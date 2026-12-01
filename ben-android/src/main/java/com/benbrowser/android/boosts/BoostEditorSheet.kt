/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.boosts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import com.benbrowser.android.ui.BenSlider
import com.benbrowser.core.boosts.Boost
import com.benbrowser.core.boosts.TextCase

/**
 * Zen's Boost editor for the current site: colors, text, Zap and custom CSS.
 * Every change is applied live; [onChange] saves it and refreshes the page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoostEditorSheet(initial: Boost, onChange: (Boost) -> Unit, onZap: () -> Unit, onDelete: () -> Unit, onShare: (Boost) -> Unit, dismiss: () -> Unit) {
    var b by remember(initial.id) { mutableStateOf(initial) }
    fun set(nb: Boost) { b = nb; onChange(nb) }

    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(b.domain, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(checked = b.enabled, onCheckedChange = { set(b.copy(enabled = it)) })
            }
            Labeled(stringResource(R.string.ben_boost_brightness)) { BenSlider(value = b.brightness.toFloat(), onValueChange = { set(b.copy(brightness = it.toDouble())) }, valueRange = 0.5f..1.5f) }
            Labeled(stringResource(R.string.ben_boost_contrast)) { BenSlider(value = b.contrast.toFloat(), onValueChange = { set(b.copy(contrast = it.toDouble())) }, valueRange = 0.5f..1.5f) }
            Labeled(stringResource(R.string.ben_boost_saturation)) { BenSlider(value = b.saturation.toFloat(), onValueChange = { set(b.copy(saturation = it.toDouble())) }, valueRange = 0f..1.5f) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.ben_boost_dark), Modifier.weight(1f))
                Switch(checked = b.invert, onCheckedChange = { set(b.copy(invert = it)) })
            }
            Labeled(stringResource(R.string.ben_boost_text_size)) { BenSlider(value = b.textScale.toFloat(), onValueChange = { set(b.copy(textScale = it.toDouble())) }, valueRange = 0.8f..1.6f) }
            Text(stringResource(R.string.ben_boost_case), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextCase.values().forEach { c ->
                    FilterChip(selected = b.textCase == c, onClick = { set(b.copy(textCase = c)) }, label = { Text(caseLabel(c)) })
                }
            }
            Text(stringResource(R.string.ben_boost_font), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(null, "serif", "sans-serif", "monospace").forEach { f ->
                    FilterChip(selected = b.fontFamily == f, onClick = { set(b.copy(fontFamily = f)) }, label = { Text(f ?: stringResource(R.string.ben_boost_original)) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.ben_boost_zapped, b.zapped.size), Modifier.weight(1f))
                if (b.zapped.isNotEmpty()) TextButton(onClick = { set(b.copy(zapped = emptyList())) }) { Text(stringResource(R.string.ben_boost_unzap_all)) }
                TextButton(onClick = { onZap(); dismiss() }) { Text(stringResource(R.string.ben_boost_zap)) }
            }
            OutlinedTextField(
                value = b.customCss,
                onValueChange = { set(b.copy(customCss = it)) },
                label = { Text(stringResource(R.string.ben_boost_css)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Row {
                TextButton(onClick = { set(Boost(id = b.id, domain = b.domain)) }) { Text(stringResource(R.string.ben_boost_reset)) }
                TextButton(onClick = { onShare(b) }) { Text(stringResource(R.string.ben_share)) }
                TextButton(onClick = { onDelete(); dismiss() }) { Text(stringResource(R.string.ben_delete)) }
            }
        }
    }
}

@Composable
private fun Labeled(label: String, content: @Composable () -> Unit) {
    Column { Text(label, style = MaterialTheme.typography.labelLarge); content() }
}

@Composable
private fun caseLabel(c: TextCase): String = when (c) {
    TextCase.ORIGINAL -> stringResource(R.string.ben_boost_original)
    TextCase.UPPER -> "AB"
    TextCase.LOWER -> "ab"
    TextCase.CAPITALIZE -> "Ab"
}
