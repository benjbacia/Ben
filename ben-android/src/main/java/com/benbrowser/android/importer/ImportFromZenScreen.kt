/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.importer

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.benbrowser.android.R
import com.benbrowser.core.importer.ZenImport
import com.benbrowser.core.importer.ZenImporter
import com.benbrowser.core.state.BenAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed class ImportUi {
    object Idle : ImportUi()
    object Reading : ImportUi()
    data class Ready(val data: ZenImport) : ImportUi()
    data class Error(val message: String) : ImportUi()
    object Done : ImportUi()
}

/**
 * Import from Zen desktop: the user copies `zen-sessions.jsonlz4` from their
 * Zen profile folder to the phone, then picks it here.
 */
@Composable
fun ImportFromZenScreen(dispatch: (BenAction) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ui by remember { mutableStateOf<ImportUi>(ImportUi.Idle) }
    var includeOpenTabs by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        ui = ImportUi.Reading
        scope.launch {
            ui = withContext(Dispatchers.IO) { read(context, uri) }
        }
    }

    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.ben_import_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.ben_import_how))
        when (val s = ui) {
            ImportUi.Idle -> Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.ben_import_pick)) }
            ImportUi.Reading -> CircularProgressIndicator()
            is ImportUi.Error -> {
                Text(s.message, color = MaterialTheme.colorScheme.error)
                Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.ben_import_pick)) }
            }
            is ImportUi.Ready -> {
                Text(stringResource(R.string.ben_import_found, s.data.spaces.size, s.data.pinnedCount, s.data.folders.size, s.data.normalCount))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.ben_import_open_tabs), Modifier.weight(1f))
                    Switch(checked = includeOpenTabs, onCheckedChange = { includeOpenTabs = it })
                }
                Button(onClick = {
                    dispatch(BenAction.ImportZen(s.data, includeNormalTabs = includeOpenTabs))
                    ui = ImportUi.Done
                }) { Text(stringResource(R.string.ben_import_go)) }
            }
            ImportUi.Done -> Text(stringResource(R.string.ben_import_done))
        }
        TextButton(onClick = onClose) { Text(stringResource(R.string.ben_close)) }
    }
}

private fun read(context: Context, uri: Uri): ImportUi = try {
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > 64L * 1024 * 1024) throw ZenImporter.ImportException("The file is too large to be a Zen session")
            out.write(buf, 0, n)
        }
        out.toByteArray()
    } ?: throw ZenImporter.ImportException("Could not open the file")
    val data = ZenImporter.parse(bytes)
    if (data.spaces.isEmpty() && data.tabs.isEmpty()) ImportUi.Error("No spaces or tabs found in this file") else ImportUi.Ready(data)
} catch (e: ZenImporter.ImportException) {
    ImportUi.Error(e.message ?: "Import failed")
} catch (e: Exception) {
    ImportUi.Error("Import failed: ${e.message}")
}
