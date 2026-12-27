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

package arun.com.chromer.ui.history

import arun.com.chromer.data.history.StoredPages
import android.app.Application
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.data.history.FailingHistory
import arun.com.chromer.data.history.ModernHistoryRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.history.ModernHistoryViewModel
import arun.com.chromer.settings.Preferences
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import arun.com.chromer.util.TestClock
import arun.com.chromer.util.events.EventBus
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The real History screen, view model and repository over a history that cannot be read: the
 * error with Retry shows, not the empty history, and Retry shows the rows once history opens.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class HistoryUnreadableTest {

  @get:Rule(order = 0)
  val uiDispatcherReset = UiDispatcherResetRule()

  @get:Rule(order = 1)
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val history = FailingHistory(RuntimeEnvironment.getApplication(), storedAt = TEST_NOW)

  @After
  fun tearDown() = history.close()

  private fun showHistory() {
    val preferences = mockk<Preferences>(relaxed = true) {
      every { historyDisabled() } returns false
      every { fullIncognitoMode() } returns false
      every { customTabPackage() } returns null
    }
    val viewModel = ModernHistoryViewModel(
      ModernHistoryRepository(history.database, Dispatchers.IO, StoredPages {}),
      preferences,
      mockk<UserPreferencesRepository>(relaxed = true),
      mockk<EventBus>(relaxed = true),
      mockk<TabsManager>(relaxed = true),
      TestClock(TEST_NOW),
    )
    composeRule.setContent { ChromerTheme(themeMode = ThemeMode.Light) { HistoryScreen(onBack = {}, viewModel = viewModel) } }
  }

  private fun waitForText(text: String) =
    composeRule.waitUntil(10_000) { composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

  @Test
  fun historyThatCannotBeReadShowsItsErrorWithRetry() {
    showHistory()

    waitForText("History could not be loaded")
    composeRule.onNodeWithText("Retry").assertExists()
    composeRule.onNodeWithText("No history yet").assertDoesNotExist()
  }

  @Test
  fun retryShowsTheRowsOnceHistoryOpens() {
    showHistory()
    waitForText("History could not be loaded")

    history.failing = false
    composeRule.onNodeWithText("Retry").performClick()

    waitForText(FailingHistory.STORED_TITLE)
  }
}
