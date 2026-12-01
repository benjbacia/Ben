/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android

import android.content.Context
import com.benbrowser.android.boosts.BoostsFeature
import com.benbrowser.android.boosts.BoostsRepository
import com.benbrowser.android.fenix.BenMiddleware
import com.benbrowser.android.fenix.FenixEffectHandler
import com.benbrowser.android.persist.BenStorage
import com.benbrowser.core.palette.UsageStats
import com.benbrowser.core.state.BenAction
import com.benbrowser.core.state.BenEffectHandler
import com.benbrowser.core.state.BenStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import mozilla.components.browser.state.store.BrowserStore

/**
 * Everything Ben adds to Fenix, created once per process.
 *
 * In the Fenix fork: create it in `Components` (next to `core`), pass
 * [middleware] into the BrowserStore's middleware list in `Core.kt`, and call
 * [onBrowserStoreReady] once the BrowserStore exists. See INTEGRATION.md.
 */
class BenComponents(
    context: Context,
    browserStore: (() -> BrowserStore)? = null,
) {
    /**
     * Set by [attachBrowserStore]. Ben can be created before Fenix's BrowserStore
     * exists (its middleware is part of that store), so the store is attached later.
     */
    @Volatile private var browserStoreProvider: (() -> BrowserStore)? = browserStore

    fun attachBrowserStore(provider: () -> BrowserStore) {
        if (browserStoreProvider == null) browserStoreProvider = provider
    }

    private fun browserStore(): BrowserStore = checkNotNull(browserStoreProvider) { "BrowserStore not attached yet" }()

    val appContext: Context = context.applicationContext

    /** Set at startup (BenStartup); used by screens that show pages. */
    @Volatile var engine: mozilla.components.concept.engine.Engine? = null

    /** Set when Boosts is installed (BenStartup). */
    @Volatile var boostsFeature: BoostsFeature? = null

    /** Browser-screen requests from the palette, such as "New Boost". */
    val browserRequests = kotlinx.coroutines.flow.MutableSharedFlow<com.benbrowser.core.palette.UiCommand>(extraBufferCapacity = 4)

    fun browserStoreOrNull(): BrowserStore? = runCatching { browserStore() }.getOrNull()

    val storage = BenStorage(appContext)

    /** Resolves the BrowserStore on first use, so the two stores can be built in either order. */
    val effects: FenixEffectHandler by lazy { FenixEffectHandler(browserStore()) }

    val store: BenStore by lazy {
        BenStore(storage.loadState()).also { s ->
            // Effects need the BrowserStore; before it is attached there is nothing to act on.
            s.effectHandler = BenEffectHandler { if (browserStoreProvider != null) effects.handle(it) }
            s.observe(storage::saveState)
            s.dispatch(BenAction.EnsureDefaultSpace())
        }
    }

    /** Add this to Fenix's BrowserStore middleware list. */
    val middleware = BenMiddleware(benStore = { store }, onStoreSeen = { bs -> attachBrowserStore { bs } })

    val boosts: BoostsRepository by lazy { BoostsRepository(storage) }

    private val _usage = MutableStateFlow(UsageStats())
    val usage: StateFlow<UsageStats> = _usage

    @Volatile private var started = false

    /**
     * Call once the BrowserStore exists. Ben does not reconcile tabs here: Fenix
     * restores its saved tabs a moment later, and the middleware reconciles when
     * that restore arrives (reconciling earlier could lose or duplicate tabs).
     */
    fun onBrowserStoreReady() {
        if (started) return
        started = true
        _usage.value = storage.loadUsage()
        store // load Ben's saved state now, off the first drawer open
    }

    fun recordPaletteUse(commandId: String) {
        _usage.value = _usage.value.record(commandId)
        storage.saveUsage(_usage.value)
    }

    /** Call from the main activity's onStop. */
    fun flush() = storage.flush()

    companion object {
        @Volatile private var instance: BenComponents? = null

        fun init(context: Context, browserStore: () -> BrowserStore): BenComponents =
            init(context).also { it.attachBrowserStore(browserStore) }

        /** For Fenix's Core.kt, where the BrowserStore is still being built. */
        fun init(context: Context): BenComponents =
            instance ?: synchronized(this) { instance ?: BenComponents(context).also { instance = it } }

        fun get(): BenComponents = checkNotNull(instance) { "BenComponents.init() must run first (FenixApplication.onCreate)" }

        fun getOrNull(): BenComponents? = instance

        /**
         * Ben's ad-blocking level for Fenix's tracking-protection factory. The
         * engine can be created before Ben, so this falls back to the default.
         */
        fun currentAdBlockLevel(): com.benbrowser.core.model.AdBlockLevel =
            instance?.let { runCatching { it.store.state.settings.adBlocking }.getOrNull() } ?: com.benbrowser.core.model.BenSettings().adBlocking
    }
}
