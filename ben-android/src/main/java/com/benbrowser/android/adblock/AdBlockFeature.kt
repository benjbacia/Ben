/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.adblock

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.benbrowser.android.persist.allowDisk
import com.benbrowser.core.adblock.AdBlock
import com.benbrowser.core.model.AdBlockLevel
import com.benbrowser.core.state.BenStore
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession.TrackingProtectionPolicy
import mozilla.components.concept.engine.EngineSession.TrackingProtectionPolicy.TrackingCategory
import mozilla.components.concept.engine.EngineSession.TrackingProtectionPolicyForSessionTypes
import mozilla.components.concept.engine.webextension.EnableSource
import mozilla.components.concept.engine.webextension.InstallationMethod
import mozilla.components.concept.engine.webextension.WebExtension
import mozilla.components.feature.addons.AddonManager

/**
 * Ben's ad blocking (see [AdBlock] for the two layers).
 *
 * Start it once the engine and Fenix's AddonManager exist:
 * `AdBlockFeature(context, engine, addonManager, ben.store, reapplyPolicy).start()`.
 * [reapplyPolicy] is Fenix's hook that rebuilds its tracking-protection policy;
 * Fenix's policy factory should call [policyFor] so the ad category is included.
 */
class AdBlockFeature(
    context: Context,
    private val engine: Engine,
    private val addonManager: AddonManager,
    private val store: BenStore,
    private val reapplyPolicy: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val prefs by lazy { allowDisk { appContext.getSharedPreferences("ben_adblock", Context.MODE_PRIVATE) } }
    private val main = Handler(Looper.getMainLooper())
    private var lastLevel: AdBlockLevel? = null
    private var stop: (() -> Unit)? = null

    fun start() {
        if (stop != null) return
        stop = store.observe { state ->
            val level = state.settings.adBlocking
            val previous = lastLevel
            if (level == previous) return@observe
            lastLevel = level
            main.post {
                reapplyPolicy()
                syncUBlock(level, if (previous == null) AdBlock.Trigger.STARTUP else AdBlock.Trigger.LEVEL_CHANGED)
            }
        }
    }

    fun stop() {
        stop?.invoke()
        stop = null
    }

    private fun syncUBlock(level: AdBlockLevel, trigger: AdBlock.Trigger) {
        engine.listInstalledWebExtensions(
            onSuccess = { extensions ->
                val ublock = extensions.firstOrNull { it.id == AdBlock.UBLOCK_ID }
                val step = AdBlock.decide(level, installed = ublock != null, enabled = ublock?.isEnabled() == true, memory = memory(), trigger = trigger)
                main.post { perform(step, ublock) }
            },
            onError = { e -> Log.w(TAG, "Could not list extensions", e) },
        )
    }

    private fun perform(step: AdBlock.Step, ublock: WebExtension?) {
        when (step) {
            AdBlock.Step.INSTALL -> addonManager.installAddon(
                url = AdBlock.UBLOCK_XPI_URL,
                installationMethod = InstallationMethod.ONBOARDING,
                onSuccess = { remember(AdBlock.afterInstall(memory(), success = true)) },
                onError = { e ->
                    Log.w(TAG, "uBlock Origin install failed; will retry at next launch", e)
                    remember(AdBlock.afterInstall(memory(), success = false))
                },
            )
            AdBlock.Step.ENABLE -> ublock?.let { engine.enableWebExtension(it, EnableSource.USER) }
            AdBlock.Step.DISABLE -> ublock?.let { engine.disableWebExtension(it, EnableSource.USER, onSuccess = {}) }
            AdBlock.Step.NOTHING -> Unit
        }
    }

    private fun memory() = allowDisk {
        AdBlock.Memory(
            installedByBen = prefs.getBoolean(KEY_INSTALLED, false),
            failedAttempts = prefs.getInt(KEY_FAILED, 0),
        )
    }

    private fun remember(m: AdBlock.Memory) {
        prefs.edit().putBoolean(KEY_INSTALLED, m.installedByBen).putInt(KEY_FAILED, m.failedAttempts).apply()
    }

    companion object {
        private const val TAG = "BenAdBlock"
        private const val KEY_INSTALLED = "ublock_installed_by_ben"
        private const val KEY_FAILED = "ublock_failed_attempts"

        /**
         * The tracking-protection policy for a level. Fenix's
         * TrackingProtectionPolicyFactory should return this (for normal and
         * private tabs) whenever the user hasn't chosen a custom setup.
         */
        fun policyFor(level: AdBlockLevel): TrackingProtectionPolicyForSessionTypes {
            val categories = AdBlock.categoriesFor(level).map {
                when (it) {
                    AdBlock.Category.ADS -> TrackingCategory.AD
                    AdBlock.Category.ANALYTICS -> TrackingCategory.ANALYTICS
                    AdBlock.Category.SOCIAL -> TrackingCategory.SOCIAL
                    AdBlock.Category.CRYPTOMINING -> TrackingCategory.CRYPTOMINING
                    AdBlock.Category.FINGERPRINTING -> TrackingCategory.FINGERPRINTING
                    AdBlock.Category.TRACKING_CONTENT -> TrackingCategory.SCRIPTS_AND_SUB_RESOURCES
                    AdBlock.Category.EMAIL_TRACKERS -> TrackingCategory.EMAIL
                }
            }.toTypedArray()
            return TrackingProtectionPolicy.select(
                trackingCategories = categories,
                strictSocialTrackingProtection = level == AdBlockLevel.STRICT,
                cookiePurging = level != AdBlockLevel.OFF,
            )
        }
    }
}
