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

package arun.com.chromer.ui.perapp

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.data.apps.AppRepository
import arun.com.chromer.data.common.App
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * An app list that cannot be read shows an error with Retry, never an empty space under the switch;
 * the view model marks a failed first load, clears the mark on success, and keeps a shown list.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class PerAppLoadErrorTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val context: Application get() = ApplicationProvider.getApplicationContext()

  @Test
  fun aFailedFirstLoadShowsTheErrorWithRetryUnderTheSwitch() {
    var refreshes = 0
    composeRule.setContent {
      ChromerTheme {
        PerAppContent(
          state = PerAppState(loadFailed = true),
          enabled = false,
          onBack = {},
          onSearch = {},
          onRefresh = { refreshes++ },
          onMaster = {},
          onBlacklist = { _, _ -> },
          onIncognito = { _, _ -> },
        )
      }
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("row-blacklist_preference").assertIsDisplayed()
    composeRule.onNodeWithTag("per-app-error").assertIsDisplayed()
    composeRule.onNodeWithText(context.getString(R.string.per_app_error_title)).assertIsDisplayed()
    composeRule.onNodeWithText(context.getString(R.string.retry)).performClick()
    assertThat(refreshes).isEqualTo(1)
  }

  @Test
  fun aLoadedListWithNoAppsSaysSoInsteadOfStayingBlank() {
    composeRule.setContent {
      ChromerTheme {
        PerAppContent(
          state = PerAppState(apps = emptyList()),
          enabled = false,
          onBack = {},
          onSearch = {},
          onRefresh = {},
          onMaster = {},
          onBlacklist = { _, _ -> },
          onIncognito = { _, _ -> },
        )
      }
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("row-blacklist_preference").assertIsDisplayed()
    composeRule.onNodeWithTag("per-app-empty").assertIsDisplayed()
    composeRule.onNodeWithTag("per-app-error").assertDoesNotExist()
  }

  // The view model, on a test main dispatcher of its own (set only inside these cases).

  private val twoApps = listOf(App("Alpha", "com.alpha", false, false, 0), App("Beta", "com.beta", true, false, 0))

  private fun withViewModel(allApps: AppRepository.() -> Unit, block: suspend TestScope.(PerAppViewModel) -> Unit) {
    val dispatcher = StandardTestDispatcher()
    val repository = mockk<AppRepository>().apply(allApps)
    val preferences = mockk<UserPreferencesRepository>()
    every { preferences.snapshot } returns MutableStateFlow(emptyPreferences())
    every { preferences.current() } returns emptyPreferences()
    coEvery { preferences.setValue(any(), any()) } just runs
    Dispatchers.setMain(dispatcher)
    try {
      runTest(dispatcher) {
        val vm = PerAppViewModel(context, repository, preferences, dispatcher)
        advanceUntilIdle()
        block(vm)
      }
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun aFailedFirstLoadIsMarkedAndRetryLoadsTheList() = withViewModel({
    coEvery { allApps() } throws IOException("package manager died") andThen twoApps
  }) { vm ->
    assertThat(vm.uiState.value.loadFailed).isTrue()
    assertThat(vm.uiState.value.apps).isNull()

    vm.load()
    advanceUntilIdle()

    assertThat(vm.uiState.value.loadFailed).isFalse()
    assertThat(vm.uiState.value.apps).hasSize(2)
  }

  @Test
  fun aFailedRefreshKeepsTheShownList() = withViewModel({
    coEvery { allApps() } returns twoApps andThenThrows IOException("package manager died")
  }) { vm ->
    vm.load()
    advanceUntilIdle()

    assertThat(vm.uiState.value.apps).hasSize(2)
    assertThat(vm.uiState.value.loadFailed).isFalse()
    assertThat(vm.uiState.value.refreshing).isFalse()
  }
}
