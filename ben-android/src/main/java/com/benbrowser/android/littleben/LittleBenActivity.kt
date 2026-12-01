/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.littleben

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.benbrowser.android.R
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession

/**
 * Little Ben: Zen's "Little Zen" for Android, a small floating window for a
 * quick lookup from anywhere (Quick Settings tile, home-screen shortcut,
 * share sheet). Its page runs in its own engine session, outside the tab
 * drawer; "Open in Ben" moves it into a real tab in the current space.
 *
 * The host app supplies the engine and how to open a URL in the main browser
 * through [LittleBen.configure].
 */
class LittleBenActivity : ComponentActivity() {

    private var session: EngineSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setLayout((resources.displayMetrics.widthPixels * 0.94).toInt(), (resources.displayMetrics.heightPixels * 0.72).toInt())
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.3f)
        setFinishOnTouchOutside(true)

        val engine = LittleBen.engine ?: run { finish(); return }
        val initial = intent?.getStringExtra(Intent.EXTRA_TEXT) ?: intent?.dataString
        val s = engine.createSession(private = false)
        session = s
        setContent {
            MaterialTheme {
                Surface { LittleBenContent(engine, s, initial, onOpenInBen = ::openInBen, onClose = ::finish) }
            }
        }
    }

    private fun openInBen(url: String) {
        LittleBen.openInMainBrowser?.invoke(this, url)
        finish()
    }

    override fun onDestroy() {
        session?.close()
        session = null
        super.onDestroy()
    }
}

@Composable
private fun LittleBenContent(engine: Engine, session: EngineSession, initial: String?, onOpenInBen: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var input by remember { mutableStateOf(initial.orEmpty()) }
    var current by remember { mutableStateOf<String?>(null) }

    DisposableEffect(session) {
        val observer = object : EngineSession.Observer {
            override fun onLocationChange(url: String, hasUserGesture: Boolean) { current = url; input = url }
        }
        session.register(observer)
        initial?.takeIf { it.isNotBlank() }?.let { val u = LittleBen.toUrl(it); current = u; session.loadUrl(u) }
        onDispose { session.unregister(observer) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.ben_little_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { val u = LittleBen.toUrl(input); current = u; session.loadUrl(u) }),
                modifier = Modifier.weight(1f),
            )
            current?.let { url -> TextButton(onClick = { onOpenInBen(url) }) { Text(stringResource(R.string.ben_open_in_ben)) } }
            TextButton(onClick = onClose) { Text(stringResource(R.string.ben_close)) }
        }
        AndroidView(
            factory = { engine.createView(context).also { it.render(session) }.asView() },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Wiring supplied by the app at startup. */
object LittleBen {
    var engine: Engine? = null
    var openInMainBrowser: ((Context, String) -> Unit)? = null
    /** Builds a search URL; set it from Fenix's default search engine. */
    var searchUrl: (String) -> String = { q -> "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode(q, "UTF-8") }

    fun configure(engine: Engine, openInMainBrowser: (Context, String) -> Unit, searchUrl: ((String) -> String)? = null) {
        this.engine = engine
        this.openInMainBrowser = openInMainBrowser
        searchUrl?.let { this.searchUrl = it }
    }

    /** "example.com" -> https URL; anything that does not look like an address is searched. */
    fun toUrl(input: String): String {
        val t = input.trim()
        if (t.contains("://")) return t
        val looksLikeHost = !t.contains(' ') && t.contains('.') && !t.endsWith('.')
        return if (looksLikeHost) "https://$t" else searchUrl(t)
    }

    fun intent(context: Context, text: String? = null): Intent =
        Intent(context, LittleBenActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            .apply { text?.let { putExtra(Intent.EXTRA_TEXT, it) } }
}

/** Quick Settings tile: one tap opens Little Ben over whatever app is on screen. */
class LittleBenTileService : TileService() {
    override fun onClick() {
        super.onClick()
        val intent = LittleBen.intent(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
