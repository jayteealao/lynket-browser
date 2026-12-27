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

package arun.com.chromer.ui.home

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.home.ModernHomeViewModel
import arun.com.chromer.home.ModernHomeViewModel.Suggestions
import arun.com.chromer.home.foldSuggestions
import arun.com.chromer.search.suggestion.SuggestionsEngine
import arun.com.chromer.search.suggestion.items.SuggestionItem
import arun.com.chromer.search.suggestion.items.SuggestionType
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Collections

/**
 * The home search after the app was killed shows the suggestions of the restored text, and the
 * rows on screen stay while another letter is typed, until the new text's rows come.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class HomeSearchRestoreTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  @Before
  fun realTimeMain() = Dispatchers.setMain(Dispatchers.Unconfined)

  @After
  fun resetMain() = Dispatchers.resetMain()

  private val kotlinPage = HomeSearchSamples.history("Kotlin Programming Language", "https://kotlinlang.org/")

  @Composable
  private fun Host(query: String, suggestions: Suggestions, onQueryChange: (String) -> Unit = {}) {
    ChromerTheme {
      HomeScreenContent(
        state = HomeContentState(
          recents = HomeSearchSamples.recents,
          providerInfo = HomeSearchSamples.provider,
          query = query,
          suggestions = suggestions,
          searchEngines = HomeSearchSamples.engines,
        ),
        actions = HomeActions(onQueryChange = onQueryChange),
      )
    }
  }

  private fun openSearch() {
    composeRule.activity.enterTouchMode()
    composeRule.searchField().performClick()
    composeRule.waitForIdle()
  }

  @Test(timeout = 20_000)
  fun aRestoredSearchListsItsSuggestionsAgain() {
    val engine = mockk<SuggestionsEngine> {
      every { with(this@mockk) { any<Flow<String>>().suggestionsTransformer(any()) } } returns
        flowOf(SuggestionType.HISTORY to listOf<SuggestionItem>(kotlinPage))
    }
    val vm = ModernHomeViewModel(
      savedState = SavedStateHandle(mapOf("query" to "kotlin")),
      application = mockk(relaxed = true),
      historyRepository = mockk(relaxed = true),
      preferencesRepository = mockk(relaxed = true),
      tabsManager = mockk(relaxed = true),
      networkMonitor = mockk(relaxed = true),
      suggestionsEngine = engine,
      searchProviders = mockk(relaxed = true),
    )

    // No onQueryChange: the text comes back from the saved state alone.
    val restored = runBlocking { withTimeout(5_000) { vm.suggestions.first { it.history.isNotEmpty() } } }
    val query = vm.query.value
    assertThat(query).isEqualTo("kotlin")
    assertThat(restored.query).isEqualTo("kotlin")

    composeRule.setContent { Host(query = query, suggestions = restored) }
    openSearch()

    composeRule.searchField().assert(hasText("kotlin"))
    composeRule.onNodeWithText("Kotlin Programming Language").assertIsDisplayed()
  }

  @Test(timeout = 20_000)
  fun rowsStayWhileAnotherLetterIsTyped() {
    val asked = Collections.synchronizedList(mutableListOf<String>())
    fun sources(text: String) = flow {
      asked += text
      if (text == "ko") {
        emit(SuggestionType.HISTORY to listOf<SuggestionItem>(kotlinPage))
      } else {
        delay(2_000)
        emit(SuggestionType.HISTORY to listOf<SuggestionItem>(HomeSearchSamples.history("Kotlin tutorial page", "https://kotlinlang.org/docs/")))
      }
    }
    val query = MutableStateFlow("")

    composeRule.setContent {
      val suggestions by remember {
        query.foldSuggestions(200, ::sources).flowOn(Dispatchers.Default)
      }.collectAsState(Suggestions())
      val text by query.collectAsState()
      Host(query = text, suggestions = suggestions, onQueryChange = { query.value = it })
    }
    openSearch()

    composeRule.searchField().performTextInput("ko")
    composeRule.waitUntil(5_000) {
      composeRule.onAllNodesWithTextCount("Kotlin Programming Language") > 0
    }

    composeRule.searchField().performTextInput("t")
    composeRule.waitUntil(5_000) { "kot" in asked }
    composeRule.waitForIdle()

    // The new text is asked for and has not answered: the rows of "ko" are still on screen.
    composeRule.onNodeWithText("Kotlin Programming Language").assertIsDisplayed()

    composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTextCount("Kotlin tutorial page") > 0 }
    composeRule.onNodeWithText("Kotlin tutorial page").assertIsDisplayed()
  }

  private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(text: String) =
    onAllNodes(hasText(text)).fetchSemanticsNodes().size
}
