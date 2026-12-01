/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.boosts

import android.util.Log
import com.benbrowser.android.persist.BenStorage
import com.benbrowser.core.boosts.Boost
import com.benbrowser.core.boosts.BoostCss
import com.benbrowser.core.state.SpaceRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import mozilla.components.lib.state.ext.flowScoped
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** Boosts saved per domain. */
class BoostsRepository(private val storage: BenStorage) {
    private val _boosts = MutableStateFlow(storage.loadBoosts())
    val boosts: StateFlow<List<Boost>> = _boosts

    fun forUrl(url: String): Boost? = BoostCss.forUrl(_boosts.value, url)

    fun upsert(boost: Boost) {
        _boosts.value = _boosts.value.filterNot { it.id == boost.id } + boost
        storage.saveBoosts(_boosts.value)
    }

    fun delete(id: String) {
        _boosts.value = _boosts.value.filterNot { it.id == id }
        storage.saveBoosts(_boosts.value)
    }

    fun addZapped(domain: String, selector: String) {
        if (!BoostCss.isSafeSelector(selector)) return
        val host = SpaceRouter.normalizeHost(domain)
        val existing = _boosts.value.firstOrNull { it.domain == host }
            ?: Boost(id = java.util.UUID.randomUUID().toString(), domain = host)
        upsert(existing.copy(zapped = (existing.zapped + selector).distinct()))
    }
}

/**
 * Applies Boosts with a built-in WebExtension (assets/extensions/ben-boosts).
 * The content script asks for its page's CSS through native messaging and
 * reports elements the user Zaps. Install once at startup:
 * `BoostsFeature(engine, store, repo).install()`.
 */
class BoostsFeature(
    private val engine: Engine,
    private val browserStore: BrowserStore,
    private val repository: BoostsRepository,
    /** Ben's "Hide subscription banners" setting. */
    private val hideBanners: () -> Boolean = { false },
) {
    private var extension: WebExtension? = null
    private val registered = java.util.Collections.newSetFromMap(java.util.WeakHashMap<EngineSession, Boolean>())
    private val zapRequests = java.util.Collections.newSetFromMap(java.util.WeakHashMap<EngineSession, Boolean>())

    fun install() {
        engine.installBuiltInWebExtension(
            id = EXTENSION_ID,
            url = EXTENSION_URL,
            onSuccess = { ext ->
                extension = ext
                registerForAllSessions()
            },
            onError = { e -> Log.e(TAG, "Could not install the Boosts extension", e) },
        )
        // Register a handler for every new engine session as tabs gain one.
        browserStore.flowScoped(dispatcher = Dispatchers.Main) { flow ->
            flow.map { state -> state.tabs.mapNotNull { it.engineState.engineSession } }
                .distinctUntilChangedBy { sessions -> sessions.map { System.identityHashCode(it) } }
                .collect { registerForAllSessions() }
        }
    }

    private fun registerForAllSessions() {
        val ext = extension ?: return
        browserStore.state.tabs.mapNotNull { it.engineState.engineSession }.forEach { session ->
            if (registered.add(session)) ext.registerContentMessageHandler(session, NATIVE_APP, Handler(session))
        }
    }

    /** Tell the open pages of [domain] to re-read their Boost (after an edit). */
    fun refresh(domain: String? = null) {
        val ext = extension ?: return
        browserStore.state.tabs.forEach { tab ->
            val session = tab.engineState.engineSession ?: return@forEach
            if (domain != null && SpaceRouter.hostOf(tab.content.url)?.let { it == domain || it.endsWith(".$domain") } != true) return@forEach
            ext.getConnectedPort(NATIVE_APP, session)?.postMessage(JSONObject().put("type", "refresh"))
        }
    }

    /** Start Zap mode in [session]: the next taps hide elements instead of clicking them. */
    fun startZap(session: EngineSession) {
        zapRequests.add(session)
        extension?.getConnectedPort(NATIVE_APP, session)?.postMessage(JSONObject().put("type", "zap"))
    }

    private inner class Handler(private val session: EngineSession) : MessageHandler {
        override fun onPortConnected(port: Port) {
            if (zapRequests.remove(session)) port.postMessage(JSONObject().put("type", "zap"))
        }

        override fun onPortMessage(message: Any, port: Port) {
            handle(message)?.let { port.postMessage(it) }
        }

        override fun onMessage(message: Any, source: EngineSession?): Any? = handle(message)

        private fun handle(message: Any): JSONObject? {
            val msg = message as? JSONObject ?: return null
            val url = msg.optString("url")
            return when (msg.optString("type")) {
                "getCss" -> cssReply(url)
                "zapped" -> {
                    val host = SpaceRouter.hostOf(url) ?: return null
                    repository.addZapped(host, msg.optString("selector"))
                    cssReply(url)
                }
                else -> null
            }
        }
    }

    private fun cssReply(url: String): JSONObject = JSONObject()
        .put("type", "css")
        .put("css", repository.forUrl(url)?.let(BoostCss::generate) ?: "")
        .put("hideBanners", hideBanners() && SpaceRouter.hostOf(url) != null)

    companion object {
        const val EXTENSION_ID = "boosts@benbrowser.app"
        const val EXTENSION_URL = "resource://android/assets/extensions/ben-boosts/"
        const val NATIVE_APP = "benBoosts"
        private const val TAG = "BoostsFeature"
    }
}
