/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.fenix

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.benbrowser.android.BenComponents
import com.benbrowser.android.adblock.AdBlockFeature
import com.benbrowser.android.boosts.BoostsFeature
import com.benbrowser.android.littleben.LittleBen
import com.benbrowser.android.persist.allowDisk
import com.benbrowser.android.livefolders.LiveFolderWorker
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.feature.addons.AddonManager

/**
 * Ben's startup, called from FenixApplication by one-line hooks that
 * fenix-integration/apply.py adds. Everything here is wrapped so a failure in
 * Ben's extras can never stop Firefox itself from starting.
 */
object BenStartup {

    private const val TAG = "BenStartup"

    /** After Fenix creates its BrowserStore. */
    fun onStoreReady(context: Context, engine: Engine, browserStore: BrowserStore) = guard("store") {
        val ben = BenComponents.init(context) { browserStore }
        ben.engine = engine
        ben.onBrowserStoreReady()
        allowDisk { LiveFolderWorker.schedule(context) }
        LittleBen.configure(
            engine = engine,
            openInMainBrowser = { ctx, url ->
                // Hand the link to Ben itself; Fenix's intent handling opens it in a tab.
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .setPackage(ctx.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            },
        )
    }

    /** After Fenix's add-on support is ready. [reapplyPolicy] rebuilds Fenix's tracking protection. */
    fun onWebExtensionsReady(
        context: Context,
        engine: Engine,
        browserStore: BrowserStore,
        addonManager: AddonManager,
        reapplyPolicy: () -> Unit,
    ) = guard("extensions") {
        val ben = BenComponents.init(context) { browserStore }
        ben.engine = engine

        val boosts = BoostsFeature(engine, browserStore, ben.boosts) { ben.store.state.settings.hideSubscriptionBanners }
        boosts.install()
        ben.boostsFeature = boosts

        // Re-apply Boosts on open pages when the banner setting changes.
        var lastBanners: Boolean? = null
        ben.store.observe { state ->
            val on = state.settings.hideSubscriptionBanners
            if (lastBanners != null && on != lastBanners) boosts.refresh()
            lastBanners = on
        }

        AdBlockFeature(context, engine, addonManager, ben.store, reapplyPolicy).start()
    }

    /** From the main activity's onStop. */
    fun onStop() = guard("stop") { BenComponents.getOrNull()?.flush() }

    private inline fun guard(where: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.e(TAG, "Ben failed during $where; continuing without it", e)
        } catch (e: LinkageError) {
            Log.e(TAG, "Ben failed during $where; continuing without it", e)
        }
    }
}
