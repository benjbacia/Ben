/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.glance

import com.benbrowser.core.model.GlanceTrigger
import com.benbrowser.core.state.BenAction
import com.benbrowser.core.state.BenStore
import mozilla.components.concept.engine.HitResult
import mozilla.components.feature.contextmenu.ContextMenuCandidate
import mozilla.components.feature.contextmenu.isHttpLink

/**
 * "Glance" in the long-press link menu, Zen's quickest way to preview a link.
 * Add it first in Fenix's context menu candidates (ContextMenuCandidate list
 * built in BaseBrowserFragment) so it sits at the top of the menu.
 */
object GlanceContextMenu {

    fun candidate(store: BenStore, label: String): ContextMenuCandidate = ContextMenuCandidate(
        id = "ben.glance",
        label = label,
        showFor = { tab, hit ->
            !tab.content.private &&
                store.state.settings.glanceTrigger != GlanceTrigger.OFF &&
                hit.isHttpLink() &&
                store.state.tab(tab.id) != null
        },
        action = { tab, hit -> store.dispatch(BenAction.OpenGlance(linkOf(hit), tab.id)) },
    )

    private fun linkOf(hit: HitResult): String = when (hit) {
        is HitResult.IMAGE_SRC -> hit.uri
        else -> hit.src
    }
}
