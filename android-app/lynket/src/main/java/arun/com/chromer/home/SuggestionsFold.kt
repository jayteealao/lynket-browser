/*
 *  Lynket
 *
 *  Copyright (C) 2026 Arunkumar
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */

package arun.com.chromer.home

import arun.com.chromer.home.ModernHomeViewModel.Suggestions
import arun.com.chromer.search.suggestion.items.SuggestionItem
import arun.com.chromer.search.suggestion.items.SuggestionType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan

/** What happened to the search text, in the order the suggestion sources answer. */
private sealed interface FoldEvent {
  /** A new text: the rows on screen stay until its sources answer. */
  data class Start(val text: String) : FoldEvent

  data class Answer(val type: SuggestionType, val items: List<SuggestionItem>) : FoldEvent

  /** Every source has answered for [text]; a type that did not answer has no rows for it. */
  data class Done(val text: String) : FoldEvent

  /** A blank text: no rows. */
  data class Reset(val text: String) : FoldEvent
}

private data class FoldState(val suggestions: Suggestions, val answered: Set<SuggestionType>)

/**
 * The suggestions of the search text: each source of [sources] is collected once per text (after
 * [debounceMs] of no typing), and the rows of the previous text stay on screen until the new text's
 * sources answer, so the list does not empty on each letter. A source that does not answer for the
 * new text has its rows removed once all the others have answered; a blank text removes all rows.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
internal fun Flow<String>.foldSuggestions(
  debounceMs: Long,
  sources: (String) -> Flow<Pair<SuggestionType, List<SuggestionItem>>>,
): Flow<Suggestions> = debounce(debounceMs)
  .flatMapLatest { text ->
    if (text.isBlank()) {
      flowOf<FoldEvent>(FoldEvent.Reset(text))
    } else {
      flow<FoldEvent> {
        emit(FoldEvent.Start(text))
        emitAll(sources(text).map { (type, items) -> FoldEvent.Answer(type, items) })
        emit(FoldEvent.Done(text))
      }
    }
  }
  .scan(FoldState(Suggestions(), emptySet())) { state, event ->
    when (event) {
      is FoldEvent.Start -> FoldState(state.suggestions.copy(query = event.text), emptySet())
      is FoldEvent.Answer -> FoldState(state.suggestions.with(event.type, event.items), state.answered + event.type)
      is FoldEvent.Done -> state.copy(
        suggestions = SuggestionType.entries
          .filterNot { it in state.answered }
          .fold(state.suggestions) { suggestions, type -> suggestions.with(type, emptyList()) },
      )
      is FoldEvent.Reset -> FoldState(Suggestions(query = event.text), emptySet())
    }
  }
  .map { it.suggestions }
  .distinctUntilChanged()

private fun Suggestions.with(type: SuggestionType, items: List<SuggestionItem>): Suggestions = when (type) {
  SuggestionType.COPY -> copy(copy = items)
  SuggestionType.GOOGLE -> copy(google = items)
  SuggestionType.HISTORY -> copy(history = items)
}
