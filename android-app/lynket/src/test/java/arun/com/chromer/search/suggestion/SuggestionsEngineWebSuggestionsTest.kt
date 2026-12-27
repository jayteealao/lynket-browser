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

package arun.com.chromer.search.suggestion

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import arun.com.chromer.data.history.HistoryRepository
import arun.com.chromer.home.MainDispatcherRule
import arun.com.chromer.search.provider.SearchProviders
import arun.com.chromer.settings.Preferences
import arun.com.chromer.search.suggestion.items.SuggestionType
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Typed text reaches Google only with Google chosen and incognito off, and only where web
 * suggestions are allowed; the clipboard and History rows stay.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SuggestionsEngineWebSuggestionsTest {

  @get:Rule
  val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher())

  private val application: Application = ApplicationProvider.getApplicationContext()
  private val history = mockk<HistoryRepository> { coEvery { search(any()) } returns emptyList() }
  private var incognito = false
  private var engineName = SearchProviders.GOOGLE
  private var engineUnreadable = false
  private val preferences = mockk<Preferences> {
    every { fullIncognitoMode() } answers { incognito }
    every { searchEngineChanges() } answers {
      if (engineUnreadable) flow { awaitCancellation() } else flowOf(engineName)
    }
  }
  private val engine = SuggestionsEngine(application, history, preferences)

  @Before
  fun stubGoogle() {
    mockkObject(GoogleSuggestionsApi)
    coEvery { GoogleSuggestionsApi.getSuggestions(any(), any()) } returns listOf("kotlin flow")
  }

  @After
  fun unstub() = unmockkObject(GoogleSuggestionsApi)

  private suspend fun suggestionsFor(text: String, webSuggestions: Boolean) = withContext(Dispatchers.Default) {
    with(engine) { flowOf(text).suggestionsTransformer(webSuggestions).toList() }
  }

  @Test
  fun withoutWebSuggestionsGoogleIsNeverAsked() = runTest {
    val emitted = suggestionsFor("kotlin", webSuggestions = false)

    assertThat(emitted.map { it.first }).doesNotContain(SuggestionType.GOOGLE)
    assertThat(emitted.map { it.first }).contains(SuggestionType.HISTORY)
    coVerify(exactly = 0) { GoogleSuggestionsApi.getSuggestions(any(), any()) }
  }

  @Test
  fun withWebSuggestionsGoogleIsAskedOnce() = runTest {
    val emitted = suggestionsFor("kotlin", webSuggestions = true)

    assertThat(emitted.map { it.first }).contains(SuggestionType.GOOGLE)
    coVerify(exactly = 1) { GoogleSuggestionsApi.getSuggestions("kotlin", any()) }
  }

  @Test
  fun inIncognitoGoogleIsNeverAsked() = runTest {
    incognito = true

    val emitted = suggestionsFor("kotlin", webSuggestions = true)

    assertThat(emitted.map { it.first }).doesNotContain(SuggestionType.GOOGLE)
    assertThat(emitted.map { it.first }).contains(SuggestionType.HISTORY)
    coVerify(exactly = 0) { GoogleSuggestionsApi.getSuggestions(any(), any()) }
  }

  @Test
  fun withAnotherEngineGoogleIsNeverAsked() = runTest {
    engineName = SearchProviders.DUCKDUCKGO

    val emitted = suggestionsFor("kotlin", webSuggestions = true)

    assertThat(emitted.map { it.first }).doesNotContain(SuggestionType.GOOGLE)
    coVerify(exactly = 0) { GoogleSuggestionsApi.getSuggestions(any(), any()) }
  }

  @Test
  fun withAnUnreadableEngineTheClipboardAndHistoryRowsStillCome() = runTest {
    engineUnreadable = true

    val emitted = suggestionsFor("kotlin", webSuggestions = true)

    assertThat(emitted.map { it.first }).contains(SuggestionType.HISTORY)
    assertThat(emitted.map { it.first }).doesNotContain(SuggestionType.GOOGLE)
    coVerify(exactly = 0) { GoogleSuggestionsApi.getSuggestions(any(), any()) }
  }
}
