/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.palette

import com.benbrowser.android.BenComponents
import com.benbrowser.core.palette.CommandPalette
import com.benbrowser.core.palette.PaletteOutcome
import com.benbrowser.core.palette.UiCommand
import mozilla.components.concept.awesomebar.AwesomeBar

/**
 * Zen's quick actions in Fenix's address bar: type ">" and a command name.
 * Register it with Fenix's AwesomeBar providers (AwesomeBarView / the
 * search fragment's provider list). [onUiCommand] handles commands that need
 * Fenix (open settings, reload, share...), [titleFor] localizes titles.
 */
class PaletteSuggestionProvider(
    private val ben: BenComponents,
    private val onUiCommand: (UiCommand) -> Unit,
    private val titleFor: (commandId: String, fallback: String) -> String = { _, fallback -> fallback },
) : AwesomeBar.SuggestionProvider {

    override val id: String = "ben-command-palette"

    override fun groupTitle(): String = "Actions"

    override suspend fun onInputChanged(text: String): List<AwesomeBar.SuggestionItem> {
        // Without ">" show only the best two matches, and only for longer input, so normal search stays first.
        val explicit = CommandPalette.isPaletteQuery(text)
        if (!explicit && text.trim().length < 4) return emptyList()
        val matches = CommandPalette.search(ben.store.state, text, ben.usage.value, limit = if (explicit) 8 else 2)
            .filter { explicit || it.score >= 80 }
        return matches.mapIndexed { index, match ->
            val cmd = match.command
            AwesomeBar.Suggestion(
                provider = this,
                id = cmd.id,
                title = titleFor(cmd.id.substringBefore(':'), cmd.title),
                description = if (explicit) null else "> ${cmd.title}",
                score = Int.MAX_VALUE - index,
                onSuggestionClicked = {
                    ben.recordPaletteUse(cmd.id)
                    when (val outcome = cmd.outcome) {
                        is PaletteOutcome.Dispatch -> ben.store.dispatch(outcome.action)
                        is PaletteOutcome.Ui -> onUiCommand(outcome.command)
                    }
                },
            )
        }
    }
}
