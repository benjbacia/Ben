/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.livefolders

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.benbrowser.android.BenComponents
import com.benbrowser.core.livefolders.FetchResult
import com.benbrowser.core.livefolders.HttpGet
import com.benbrowser.core.livefolders.HttpResponse
import com.benbrowser.core.livefolders.LiveFolders
import com.benbrowser.core.state.BenAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Refreshes live folders in the background. WorkManager's shortest period is
 * 15 minutes; each run only fetches folders whose own interval (30 minutes by
 * default, as in Zen) has passed.
 */
class LiveFolderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ben = BenComponents.get()
        val now = System.currentTimeMillis()
        val force = inputData.getBoolean(KEY_FORCE, false)
        val folders = ben.store.state.folders.filter { it.live != null && (force || LiveFolders.isDue(it, now)) }
        for (folder in folders) {
            val source = folder.live ?: continue
            when (val r = LiveFolders.fetch(source, http, githubToken = GitHubTokenStore.get(applicationContext), now = now)) {
                is FetchResult.Ok -> ben.store.dispatch(BenAction.LiveFolderFetched(folder.id, r.items, now))
                is FetchResult.Failed -> ben.store.dispatch(BenAction.LiveFolderFailed(folder.id, r.reason, now))
            }
        }
        Result.success()
    }

    private val http = HttpGet { url, headers ->
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "BenBrowser-LiveFolders/1.0")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { input -> input.readNBytesCompat(MAX_BYTES) } ?: ByteArray(0)
            HttpResponse(status, body)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val PERIODIC = "ben-live-folders"
        private const val NOW = "ben-live-folders-now"
        private const val KEY_FORCE = "force"
        private const val MAX_BYTES = 5 * 1024 * 1024

        /** Call once at startup. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<LiveFolderWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** The folder menu's "Refresh". */
        fun refreshNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<LiveFolderWorker>()
                .setInputData(androidx.work.workDataOf(KEY_FORCE to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
        val n = read(buf)
        if (n < 0) break
        total += n
        if (total > max) throw java.io.IOException("Response too large")
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/**
 * The GitHub token for the GitHub live folder, in app-private preferences
 * (other apps cannot read them). Sign-in: register a GitHub OAuth app and use
 * its device flow, then store the token here. Ask only for read access.
 */
object GitHubTokenStore {
    private const val FILE = "ben_github"
    private const val KEY = "token"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun get(context: Context): String? = prefs(context).getString(KEY, null)

    fun set(context: Context, token: String?) {
        prefs(context).edit().apply { if (token == null) remove(KEY) else putString(KEY, token) }.apply()
    }
}
