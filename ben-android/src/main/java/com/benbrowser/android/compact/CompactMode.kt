/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.compact

import com.benbrowser.core.state.BenStore

/**
 * Zen's compact mode on a phone: the toolbars hide while you read and come
 * back when you scroll up. Fenix already has hide-on-scroll ("dynamic
 * toolbar"); compact mode drives it from Ben's setting so the palette's
 * "Toggle Compact Mode" and Ben's settings screen control it.
 *
 * [applyToolbarAutoHide] is the Fenix hook: set the dynamic toolbar setting
 * and re-apply the toolbar behavior in the browser fragment (see INTEGRATION.md).
 */
class CompactModeController(
    private val store: BenStore,
    private val applyToolbarAutoHide: (Boolean) -> Unit,
) {
    private var stop: (() -> Unit)? = null
    private var last: Boolean? = null

    fun start() {
        if (stop != null) return
        stop = store.observe { state ->
            val on = state.settings.compactMode
            if (on != last) {
                last = on
                applyToolbarAutoHide(on)
            }
        }
    }

    fun stop() {
        stop?.invoke()
        stop = null
    }
}
