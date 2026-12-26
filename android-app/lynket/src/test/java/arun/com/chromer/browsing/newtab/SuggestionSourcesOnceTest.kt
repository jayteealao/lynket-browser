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

package arun.com.chromer.browsing.newtab

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import arun.com.chromer.data.history.HistoryRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.search.provider.SearchProviders
import arun.com.chromer.search.suggestion.GoogleSuggestionsApi
import arun.com.chromer.search.suggestion.SuggestionsEngine
import arun.com.chromer.settings.Preferences
import arun.com.chromer.util.Utils
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One search text asks the clipboard, Google and History once each, not once per row type. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SuggestionSourcesOnceTest {

  private val history = mockk<HistoryRepository> {
    coEvery { search(any()) } returns listOf(Website("https://kotlinlang.org/").apply { title = "Kotlin" })
  }
  private val preferences = mockk<Preferences> {
    every { fullIncognitoMode() } returns false
    every { searchEngineChanges() } returns flowOf(SearchProviders.GOOGLE)
  }

  @Before
  fun setUp() {
    // Real time on every dispatcher, so the debounces of the view model and the engine run.
    Dispatchers.setMain(Dispatchers.Unconfined)
    mockkObject(Utils, GoogleSuggestionsApi)
    every { Utils.getClipBoardText(any()) } returns "see https://example.com/x"
    every { Utils.isOnline(any()) } returns true
    coEvery { GoogleSuggestionsApi.getSuggestions(any(), any()) } returns listOf("kotlin flow")
  }

  @After
  fun tearDown() {
    unmockkObject(Utils, GoogleSuggestionsApi)
    Dispatchers.resetMain()
  }

  @Test(timeout = 10_000)
  fun eachSourceIsAskedOnce() = runBlocking {
    val engine = SuggestionsEngine(ApplicationProvider.getApplicationContext(), history, preferences)
    val providers = mockk<SearchProviders> { every { selectedProvider } returns flowOf(SearchProviders.GOOGLE_SEARCH_PROVIDER) }
    val vm = NewTabViewModel(SavedStateHandle(), engine, providers, mockk(relaxed = true))

    vm.onQueryChange("kotlin")
    val shown = withTimeout(5_000) {
      vm.suggestions.first { it.copy.isNotEmpty() && it.google.isNotEmpty() && it.history.isNotEmpty() }
    }
    // Any late second request would land in this time.
    delay(500)

    assertThat(shown.query).isEqualTo("kotlin")
    verify(exactly = 1) { Utils.getClipBoardText(any()) }
    coVerify(exactly = 1) { GoogleSuggestionsApi.getSuggestions("kotlin", any()) }
    coVerify(exactly = 1) { history.search("kotlin") }
  }
}
