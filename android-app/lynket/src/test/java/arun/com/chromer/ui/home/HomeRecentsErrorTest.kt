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

import arun.com.chromer.data.history.StoredPages
import android.app.Application
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.data.history.FailingHistory
import arun.com.chromer.data.history.ModernHistoryRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository.UserPreferences
import arun.com.chromer.home.ModernHomeViewModel
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.navigation.LynketNavigator
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.ui.theme.ChromerTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The real home over a history that cannot be read: the recents slot shows its error with Retry
 * while the provider card stays, and Retry shows the recents once history opens.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class HomeRecentsErrorTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val app: Application = ApplicationProvider.getApplicationContext()
  private val history = FailingHistory(app)

  @Before
  fun realTimeMain() = Dispatchers.setMain(Dispatchers.Unconfined)

  @After
  fun tearDown() {
    Dispatchers.resetMain()
    history.close()
  }

  private fun showHome(preferences: Flow<UserPreferences> = flowOf(UserPreferences()), tabsManager: TabsManager = mockk(relaxed = true)) {
    val viewModel = ModernHomeViewModel(
      savedState = SavedStateHandle(),
      application = app,
      historyRepository = ModernHistoryRepository(history.database, Dispatchers.IO, StoredPages {}),
      preferencesRepository = mockk<UserPreferencesRepository>(relaxed = true) {
        every { userPreferencesFlow } returns preferences
      },
      tabsManager = tabsManager,
      networkMonitor = mockk(relaxed = true),
      suggestionsEngine = mockk(relaxed = true),
      searchProviders = mockk(relaxed = true),
    )
    composeRule.setContent {
      ChromerTheme { HomeScreen(navigator = LynketNavigator(mutableListOf()), viewModel = viewModel) }
    }
  }

  private val HISTORY_ERROR_BODY = app.getString(arun.com.chromer.R.string.history_error_body)

  // The provider card has its own Retry on a device without a browser; this is the recents one.
  private val recentsRetry get() = hasText("Retry") and hasAnySibling(hasText(HISTORY_ERROR_BODY))

  private fun waitFor(matcher: androidx.compose.ui.test.SemanticsMatcher) =
    composeRule.waitUntil(10_000) { composeRule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

  @Test
  fun recentsThatCannotBeReadShowTheirErrorBesideTheProviderCard() {
    showHome()

    waitFor(hasText(HISTORY_ERROR_BODY))
    composeRule.onNode(recentsRetry).assertExists()
    composeRule.onNodeWithTag("home-provider-card").assertExists()
    composeRule.onNodeWithText("disk I/O error", substring = true).assertDoesNotExist()
  }

  @Test
  fun aFailedProviderLookupShowsWordsOfTheAppWithRetryNotTheExceptionText() {
    history.failing = false
    // A provider card for a browser with full incognito on asks the tabs manager, which fails.
    showHome(
      preferences = flowOf(UserPreferences(preferredCustomTabPackage = "com.example.browser", fullIncognitoMode = true)),
      tabsManager = mockk(relaxed = true) { every { shouldUseWebView(any()) } throws IllegalStateException("package manager is gone") },
    )

    val homeErrorBody = app.getString(arun.com.chromer.R.string.home_error_body)
    waitFor(hasText(homeErrorBody))
    composeRule.onNode(hasText("Retry") and hasAnySibling(hasText(homeErrorBody))).assertExists()
    composeRule.onNodeWithText("package manager is gone", substring = true).assertDoesNotExist()
    composeRule.onNodeWithText("Unknown error", substring = true).assertDoesNotExist()
  }

  @Test
  fun retryShowsTheRecentsOnceHistoryOpensAndTheProviderCardStays() {
    showHome()
    waitFor(hasText(HISTORY_ERROR_BODY))

    history.failing = false
    composeRule.onNode(recentsRetry).performClick()

    waitFor(hasText(FailingHistory.STORED_TITLE))
    waitFor(hasTestTag("home-provider-card"))
  }
}
