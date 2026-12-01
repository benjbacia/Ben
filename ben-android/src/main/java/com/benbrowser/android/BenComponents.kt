/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android

import android.content.Context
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
    private val browserStore: () -> BrowserStore,
) {
    private val appContext = context.applicationContext

    val storage = BenStorage(appContext)

    /** Resolves the BrowserStore on first use, so the two stores can be built in either order. */
    val effects: FenixEffectHandler by lazy { FenixEffectHandler(browserStore()) }

    val store: BenStore by lazy {
        BenStore(storage.loadState()).also { s ->
            s.effectHandler = BenEffectHandler { effects.handle(it) }
            s.observe(storage::saveState)
            s.dispatch(BenAction.EnsureDefaultSpace())
        }
    }

    /** Add this to Fenix's BrowserStore middleware list. */
    val middleware = BenMiddleware { store }

    val boosts: BoostsRepository by lazy { BoostsRepository(storage) }

    private val _usage = MutableStateFlow(UsageStats())
    val usage: StateFlow<UsageStats> = _usage

    @Volatile private var started = false

    fun onBrowserStoreReady() {
        if (started) return
        started = true
        _usage.value = storage.loadUsage()
        // The middleware reconciles again after Fenix restores its tabs (RestoreCompleteAction).
        val bs = browserStore()
        store.dispatch(BenAction.Reconcile(BenMiddleware.browserTabs(bs.state), bs.state.selectedTabId))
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
            instance ?: synchronized(this) { instance ?: BenComponents(context, browserStore).also { instance = it } }

        fun get(): BenComponents = checkNotNull(instance) { "BenComponents.init() must run first (FenixApplication.onCreate)" }
    }
}
