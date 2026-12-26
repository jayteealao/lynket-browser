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
import arun.com.chromer.search.suggestion.items.SuggestionItem.GoogleSuggestionItem
import arun.com.chromer.search.suggestion.items.SuggestionType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * The suggestions of a search text: rows of the previous text stay until the new text's sources
 * answer, a source that does not answer for the new text loses its rows once the others have, and
 * a blank text has none.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SuggestionsFoldTest {

  private fun rows(vararg titles: String): List<SuggestionItem> = titles.map { GoogleSuggestionItem(it) }

  private val asked = mutableListOf<String>()

  /** "ko" answers at once from Google and History; "kot" answers after a second, from History only. */
  private fun sources(text: String): Flow<Pair<SuggestionType, List<SuggestionItem>>> = flow {
    asked += text
    when (text) {
      "ko" -> {
        emit(SuggestionType.GOOGLE to rows("ko google"))
        emit(SuggestionType.HISTORY to rows("ko history"))
      }
      "kot" -> {
        delay(1_000)
        emit(SuggestionType.HISTORY to rows("kot history"))
      }
    }
  }

  @Test
  fun rowsStayUntilTheNewTextAnswers() = runTest {
    val query = MutableStateFlow("")
    val seen = mutableListOf<Suggestions>()
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      query.foldSuggestions(200, ::sources).collect { seen += it }
    }

    query.value = "ko"
    advanceTimeBy(201)
    runCurrent()
    assertThat(seen.last().google).isEqualTo(rows("ko google"))
    assertThat(seen.last().history).isEqualTo(rows("ko history"))

    query.value = "kot"
    advanceTimeBy(201)
    runCurrent()
    assertThat(asked).containsExactly("ko", "kot").inOrder()
    assertThat(seen.last().query).isEqualTo("kot")
    assertThat(seen.last().google).isEqualTo(rows("ko google"))
    assertThat(seen.last().history).isEqualTo(rows("ko history"))

    advanceTimeBy(1_000)
    runCurrent()
    assertThat(seen.last().history).isEqualTo(rows("kot history"))
    assertThat(seen.last().google).isEmpty()

    // No value between the first rows and the new answer emptied the History rows.
    val fromFirstRows = seen.dropWhile { it.history.isEmpty() }
    assertThat(fromFirstRows.none { it.history.isEmpty() }).isTrue()
  }

  @Test
  fun aBlankTextHasNoRows() = runTest {
    val query = MutableStateFlow("")
    val seen = mutableListOf<Suggestions>()
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      query.foldSuggestions(200, ::sources).collect { seen += it }
    }
    query.value = "ko"
    advanceTimeBy(201)
    runCurrent()
    assertThat(seen.last().all).isNotEmpty()

    query.value = "  "
    advanceTimeBy(201)
    runCurrent()

    assertThat(seen.last().all).isEmpty()
    assertThat(asked).containsExactly("ko")
  }

  @Test
  fun eachTextAsksItsSourcesOnce() = runTest {
    val query = MutableStateFlow("")
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      query.foldSuggestions(200, ::sources).collect {}
    }

    query.value = "k"
    query.value = "ko"
    advanceTimeBy(201)
    runCurrent()

    assertThat(asked).containsExactly("ko")
  }
}
