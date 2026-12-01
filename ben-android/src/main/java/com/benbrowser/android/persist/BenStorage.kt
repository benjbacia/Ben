/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.persist

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.AtomicFile
import android.util.Log
import com.benbrowser.core.boosts.Boost
import com.benbrowser.core.boosts.BoostCodec
import com.benbrowser.core.json.Json
import com.benbrowser.core.json.asList
import com.benbrowser.core.json.asObject
import com.benbrowser.core.model.BenState
import com.benbrowser.core.palette.UsageStats
import com.benbrowser.core.persist.BenStateCodec
import java.io.File

/**
 * Saves Ben's state to `files/ben/ben-session.json`, like Zen's
 * zen-sessions.jsonlz4: written atomically, at most once a second, with
 * a copy of the last good file kept as a backup to recover from.
 */
class BenStorage(context: Context) {

    // Nothing touches the disk until first use (Firefox's StrictMode watches startup).
    private val dir by lazy { allowDisk { File(context.filesDir, "ben").apply { mkdirs() } } }
    private val sessionFile by lazy { AtomicFile(File(dir, "ben-session.json")) }
    private val backupFile by lazy { AtomicFile(File(dir, "ben-session.backup.json")) }
    private val boostsFile by lazy { AtomicFile(File(dir, "boosts.json")) }
    private val usageFile by lazy { AtomicFile(File(dir, "palette-usage.json")) }

    private val thread = HandlerThread("BenStorage").apply { start() }
    private val handler = Handler(thread.looper)
    @Volatile private var pending: BenState? = null
    private var lastBackupAt = 0L

    fun loadState(): BenState = allowDisk { loadStateInner() }

    private fun loadStateInner(): BenState {
        for (file in listOf(sessionFile, backupFile)) {
            val text = read(file) ?: continue
            try {
                val state = BenStateCodec.decode(text)
                if (state.spaces.isNotEmpty()) return state
            } catch (e: Exception) {
                Log.w(TAG, "Could not read ${file.baseFile.name}, trying backup", e)
            }
        }
        return BenState()
    }

    /** Debounced: many changes in a burst become one write. */
    fun saveState(state: BenState) {
        val first = pending == null
        pending = state
        if (first) handler.postDelayed({ flush() }, 1000)
    }

    /** Writes immediately; call from onStop so nothing is lost if Android kills the app. */
    fun flush() {
        handler.post {
            val state = pending ?: return@post
            pending = null
            val text = BenStateCodec.encode(state)
            val now = System.currentTimeMillis()
            if (now - lastBackupAt > BACKUP_INTERVAL_MS && sessionFile.baseFile.exists()) {
                read(sessionFile)?.let { write(backupFile, it) }
                lastBackupAt = now
            }
            write(sessionFile, text)
        }
    }

    fun loadBoosts(): List<Boost> = allowDisk { read(boostsFile) }?.let { text ->
        runCatching { Json.parse(text).asList().mapNotNull { (it as? String)?.let(BoostCodec::decode) } }.getOrNull()
    } ?: emptyList()

    fun saveBoosts(boosts: List<Boost>) {
        handler.post { write(boostsFile, Json.stringify(boosts.map(BoostCodec::encode))) }
    }

    fun loadUsage(): UsageStats = allowDisk { read(usageFile) }?.let { text ->
        runCatching {
            val o = Json.parse(text).asObject() ?: return@runCatching null
            UsageStats(o.mapNotNull { (k, v) -> (v as? Number)?.toInt()?.let { k to it } }.toMap())
        }.getOrNull()
    } ?: UsageStats()

    fun saveUsage(usage: UsageStats) {
        handler.post { write(usageFile, Json.stringify(usage.counts)) }
    }

    private fun read(file: AtomicFile): String? = try {
        if (file.baseFile.exists()) String(file.readFully(), Charsets.UTF_8) else null
    } catch (e: Exception) {
        Log.w(TAG, "Read failed: ${file.baseFile.name}", e)
        null
    }

    private fun write(file: AtomicFile, text: String) {
        val out = try { file.startWrite() } catch (e: Exception) { Log.e(TAG, "Cannot write ${file.baseFile.name}", e); return }
        try {
            out.write(text.toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Log.e(TAG, "Write failed: ${file.baseFile.name}", e)
        }
    }

    private companion object {
        const val TAG = "BenStorage"
        const val BACKUP_INTERVAL_MS = 10 * 60_000L
    }
}
