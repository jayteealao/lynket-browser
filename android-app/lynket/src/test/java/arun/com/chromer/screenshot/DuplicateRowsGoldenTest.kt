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

package arun.com.chromer.screenshot

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.history.HistoryUiState
import arun.com.chromer.tabs.CUSTOM_TAB
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.tabs.ui.TabsUiState
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.history.HistoryActions
import arun.com.chromer.ui.history.HistoryContent
import arun.com.chromer.ui.history.TEST_NOW
import arun.com.chromer.ui.history.TEST_ZONE
import arun.com.chromer.ui.history.UiDispatcherResetRule
import arun.com.chromer.ui.history.loaded
import arun.com.chromer.ui.history.site
import arun.com.chromer.ui.home.HomeActions
import arun.com.chromer.ui.home.HomeContentState
import arun.com.chromer.ui.home.HomeScreenContent
import arun.com.chromer.ui.home.HomeSearchSamples
import arun.com.chromer.ui.home.enterTouchMode
import arun.com.chromer.ui.home.searchField
import arun.com.chromer.ui.tabs.TabsActions
import arun.com.chromer.ui.tabs.TabsContent
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.flow.flowOf
import androidx.paging.cachedIn
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the lists that once crashed or lost their place: home search with two pages of one
 * title, Tabs with two tasks of one address, and History built again with search open after a
 * scroll. Record with `./gradlew :lynket:recordRoborazziDebug`.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class DuplicateRowsGoldenTest {

  @get:Rule(order = 0)
  val uiDispatcherReset = UiDispatcherResetRule()

  @get:Rule(order = 1)
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val pagingScope = MainScope()

  @After
  fun stopPaging() = pagingScope.cancel()

  @Test
  fun home_search_two_equal_titles() {
    composeRule.setContent {
      var query by remember { mutableStateOf("") }
      ChromerTheme(themeMode = ThemeMode.Light) {
        HomeScreenContent(
          state = HomeContentState(
            recents = HomeSearchSamples.recents,
            providerInfo = HomeSearchSamples.provider,
            query = query,
            suggestions = HomeSearchSamples.twoSignIns(),
            searchEngines = HomeSearchSamples.engines,
          ),
          actions = HomeActions(onQueryChange = { query = it }),
        )
      }
    }
    composeRule.activity.enterTouchMode()
    composeRule.waitForIdle()
    composeRule.searchField().performClick()
    composeRule.waitForIdle()
    composeRule.mainClock.autoAdvance = false
    composeRule.mainClock.advanceTimeBy(1_000)
    captureScreenRoboImage()
  }

  @Test
  fun tabs_two_tasks_one_address() {
    val url = "https://accounts.example/login"
    val site = Website("Sign in", url, null, null, null, null, false, 0, 1)
    val tabs = listOf(
      TabsManager.Tab(url, CUSTOM_TAB, site, taskId = 11),
      TabsManager.Tab(url, CUSTOM_TAB, site, taskId = 12),
    )
    composeRule.setContent {
      ChromerTheme(themeMode = ThemeMode.Light) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
          TabsContent(TabsUiState.Loaded(tabs), closeIcon = true, actions = TabsActions())
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.onRoot().captureRoboImage()
  }

  @Test
  fun history_search_open_restored() {
    // Pages cached as the view model caches them, so the screen built again gets its rows at once.
    val data = flowOf(loaded((1..40).map { site(it, it.toLong()) })).cachedIn(pagingScope)
    val restoration = StateRestorationTester(composeRule)
    restoration.setContent {
      ChromerTheme(themeMode = ThemeMode.Light) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
          HistoryContent(
            state = HistoryUiState(searchOpen = true),
            items = data.collectAsLazyPagingItems(),
            providerName = "Chrome",
            actions = HistoryActions(),
            now = TEST_NOW,
            timeZone = TEST_ZONE,
          )
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history-list").performScrollToNode(hasText("Seed page 035"))
    restoration.emulateSavedInstanceStateRestore()
    composeRule.waitForIdle()
    composeRule.onRoot().captureRoboImage()
  }
}
