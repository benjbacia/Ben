/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.adblock

import com.benbrowser.core.model.AdBlockLevel

/**
 * Ben blocks ads in two layers:
 *
 * 1. Gecko's built-in content blocking, with the advertising category turned on.
 *    Fenix's default ("Standard") protection blocks trackers but not ads; Ben
 *    adds the ad category, which uses Disconnect's advertising list. This works
 *    before any page script runs and costs almost nothing.
 * 2. uBlock Origin, installed from addons.mozilla.org on first launch. It adds
 *    EasyList, EasyPrivacy, uBO's own filters and cosmetic filtering (hiding
 *    empty ad slots, video ads, anti-adblock walls), which a network list alone
 *    cannot do. It is signed by Mozilla and kept up to date by Fenix's add-on updater.
 *    Installing it at runtime, rather than shipping it inside the app, keeps
 *    uBlock Origin's GPL-3.0 code out of Ben's MPL-2.0 package.
 */
object AdBlock {

    /** uBlock Origin's add-on id on addons.mozilla.org. */
    const val UBLOCK_ID = "uBlock0@raymondhill.net"

    /** Always the latest signed release; Fenix's add-on updater handles later versions. */
    const val UBLOCK_XPI_URL = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"

    /** Gecko's content-blocking categories, named here without depending on Android Components. */
    enum class Category { ADS, ANALYTICS, SOCIAL, CRYPTOMINING, FINGERPRINTING, TRACKING_CONTENT, EMAIL_TRACKERS }

    /**
     * STANDARD = Firefox's recommended trackers + ads; nothing should break.
     * STRICT also blocks tracking scripts loaded as page content and email
     * trackers; a few embeds (some videos, comments, maps) can break, as with
     * Firefox's Strict mode.
     */
    fun categoriesFor(level: AdBlockLevel): Set<Category> = when (level) {
        AdBlockLevel.OFF -> setOf(Category.CRYPTOMINING, Category.FINGERPRINTING) // still block the harmful ones
        AdBlockLevel.STANDARD -> setOf(Category.ADS, Category.ANALYTICS, Category.SOCIAL, Category.CRYPTOMINING, Category.FINGERPRINTING)
        AdBlockLevel.STRICT -> Category.values().toSet()
    }

    fun wantsUBlock(level: AdBlockLevel): Boolean = level != AdBlockLevel.OFF

    enum class Trigger {
        /** App start: only the first install (or a retry of a failed one). */
        STARTUP,
        /** The user changed Ben's ad-blocking setting. */
        LEVEL_CHANGED,
    }

    enum class Step { INSTALL, ENABLE, DISABLE, NOTHING }

    /** What Ben remembers about uBlock Origin between launches. */
    data class Memory(
        /** Ben installed it successfully at least once. */
        val installedByBen: Boolean = false,
        /** Installs that failed (offline, AMO down); retried at startup, a few times. */
        val failedAttempts: Int = 0,
    )

    const val MAX_STARTUP_ATTEMPTS = 5

    /**
     * Decides what to do with uBlock Origin. The rule: Ben installs it once and
     * then follows the user. If they remove or disable it in the add-ons screen,
     * Ben does not put it back on its own; only turning ad blocking off and on
     * again in Ben's settings does.
     */
    fun decide(level: AdBlockLevel, installed: Boolean, enabled: Boolean, memory: Memory, trigger: Trigger): Step {
        val want = wantsUBlock(level)
        return when (trigger) {
            Trigger.STARTUP -> when {
                !want -> Step.NOTHING
                installed -> Step.NOTHING
                memory.installedByBen -> Step.NOTHING // the user removed it; respect that
                memory.failedAttempts >= MAX_STARTUP_ATTEMPTS -> Step.NOTHING
                else -> Step.INSTALL
            }
            Trigger.LEVEL_CHANGED -> when {
                want && !installed -> Step.INSTALL
                want && !enabled -> Step.ENABLE
                !want && installed && enabled -> Step.DISABLE
                else -> Step.NOTHING
            }
        }
    }

    fun afterInstall(memory: Memory, success: Boolean): Memory =
        if (success) memory.copy(installedByBen = true, failedAttempts = 0) else memory.copy(failedAttempts = memory.failedAttempts + 1)
}
