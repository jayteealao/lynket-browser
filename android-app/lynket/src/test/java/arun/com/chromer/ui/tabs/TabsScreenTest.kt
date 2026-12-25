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

package arun.com.chromer.ui.tabs

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.data.website.WebsiteRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.tabs.ARTICLE
import arun.com.chromer.tabs.CUSTOM_TAB
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.tabs.ui.ModernTabsViewModel
import arun.com.chromer.tabs.ui.TabsUiState
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Tabs screen with a fake tab manager: a tap brings the task forward and never opens a page,
 * a tab that is gone only reloads the list, swipe and the close icon finish the task, close all
 * asks first, the empty state, and a reload whenever the screen comes back.
 */
@RunWith(AndroidJUnit4::class)
class TabsScreenTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val tabsManager = mockk<TabsManager>(relaxed = true)
  private val websites = mockk<WebsiteRepository>()

  private val tabs = listOf(
    TabsManager.Tab("https://example.com/?t=a", CUSTOM_TAB),
    TabsManager.Tab("https://example.org/?t=b", ARTICLE),
  )

  private fun show(open: List<TabsManager.Tab> = tabs) {
    coEvery { tabsManager.getActiveTabs() } returns open
    every { websites.getWebsiteWithoutSaving(any()) } answers { flowOf(Website("Site ${firstArg<String>().last()}", firstArg(), null, null, null, null, false, 0, 1)) }
    val viewModel = ModernTabsViewModel(tabsManager, websites)
    composeRule.setContent { ChromerTheme(themeMode = ThemeMode.Light) { TabsScreen(onBack = {}, closeIcon = true, viewModel = viewModel) } }
    composeRule.waitForIdle()
  }

  @Test
  fun aTapBringsTheTaskForwardAndOpensNothing() {
    every { tabsManager.reOrderTab(any(), any()) } returns true
    show()
    composeRule.onNodeWithText("Site a").performClick()
    verify { tabsManager.reOrderTab(any(), match { it.url == "https://example.com/?t=a" && it.type == CUSTOM_TAB }) }
    verify(exactly = 0) { tabsManager.openUrl(any(), any(), any(), any(), any(), any(), any(), any()) }
    verify(exactly = 0) { tabsManager.openBrowsingTab(any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun aTabThatIsGoneOnlyReloadsTheList() {
    every { tabsManager.reOrderTab(any(), any()) } returns false
    show()
    coVerify(exactly = 1) { tabsManager.getActiveTabs() }
    composeRule.onNodeWithText("Site b").performClick()
    composeRule.waitForIdle()
    coVerify(exactly = 2) { tabsManager.getActiveTabs() }
    verify(exactly = 0) { tabsManager.openUrl(any(), any(), any(), any(), any(), any(), any(), any()) }
    verify(exactly = 0) { tabsManager.openBrowsingTab(any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun theCloseIconAndASwipeFinishTheTask() {
    show()
    composeRule.onAllNodesWithTag("tab-close").onFirst().performClick()
    verify { tabsManager.finishTab(any(), match { it.url == "https://example.com/?t=a" && it.type == CUSTOM_TAB }) }
    composeRule.onAllNodesWithTag("tab-row")[1].performTouchInput { swipeRight() }
    composeRule.waitForIdle()
    verify { tabsManager.finishTab(any(), match { it.url == "https://example.org/?t=b" && it.type == ARTICLE }) }
  }

  /** A close the tab manager refused leaves the tab listed: its row slides back and closes nothing more. */
  @Test
  fun aRefusedCloseBringsTheRowBack() {
    val closed = mutableListOf<String>()
    val all = listOf(
      TabsManager.Tab("https://example.com/?t=1", CUSTOM_TAB, Website("Tab 1", "https://example.com/?t=1", null, null, null, null, false, 0, 1), taskId = 1),
      TabsManager.Tab("https://example.com/?t=2", CUSTOM_TAB, Website("Tab 2", "https://example.com/?t=2", null, null, null, null, false, 0, 1), taskId = 2),
    )
    composeRule.setContent {
      ChromerTheme(themeMode = ThemeMode.Light) {
        TabsContent(TabsUiState.Loaded(all), closeIcon = true, actions = TabsActions(onClose = { closed += it.url }))
      }
    }
    composeRule.waitForIdle()
    composeRule.onAllNodesWithTag("tab-row")[1].performTouchInput { swipeRight() }
    composeRule.waitForIdle()
    assertThat(closed).containsExactly("https://example.com/?t=2")

    composeRule.mainClock.advanceTimeBy(2_000)
    composeRule.waitForIdle()

    composeRule.onNodeWithText("Tab 2").assertIsDisplayed()
    assertThat(closed).containsExactly("https://example.com/?t=2")
  }

  /** A row that leaves the list and comes back under the same key starts settled and closes nothing. */
  @Test
  fun aTabRowThatComesBackAfterASwipeStays() {
    val closed = mutableListOf<String>()
    val all = listOf(
      TabsManager.Tab("https://example.com/?t=1", CUSTOM_TAB, Website("Tab 1", "https://example.com/?t=1", null, null, null, null, false, 0, 1), taskId = 1),
      TabsManager.Tab("https://example.com/?t=2", CUSTOM_TAB, Website("Tab 2", "https://example.com/?t=2", null, null, null, null, false, 0, 1), taskId = 2),
      TabsManager.Tab("https://example.com/?t=3", CUSTOM_TAB, Website("Tab 3", "https://example.com/?t=3", null, null, null, null, false, 0, 1), taskId = 3),
    )
    val state = mutableStateOf<TabsUiState>(TabsUiState.Loaded(all))
    composeRule.setContent {
      ChromerTheme(themeMode = ThemeMode.Light) {
        TabsContent(state.value, closeIcon = true, actions = TabsActions(onClose = { closed += it.url }))
      }
    }
    composeRule.waitForIdle()
    composeRule.onAllNodesWithTag("tab-row")[1].performTouchInput { swipeRight() }
    composeRule.waitForIdle()
    assertThat(closed).containsExactly("https://example.com/?t=2")

    state.value = TabsUiState.Loaded(all - all[1])
    composeRule.waitForIdle()
    state.value = TabsUiState.Loaded(all)
    composeRule.waitForIdle()

    composeRule.onNodeWithText("Tab 2").assertIsDisplayed()
    assertThat(closed).containsExactly("https://example.com/?t=2")
  }

  @Test
  fun twoTabsOfOneAddressShowAsTwoRowsAndActOnTheTappedTask() {
    val same = "https://example.com/?t=a"
    every { tabsManager.reOrderTab(any(), any()) } returns true
    show(open = listOf(TabsManager.Tab(same, CUSTOM_TAB, taskId = 11), TabsManager.Tab(same, CUSTOM_TAB, taskId = 12)))
    composeRule.onAllNodesWithTag("tab-row").assertCountEquals(2)
    composeRule.onAllNodesWithText("Site a")[1].performClick()
    verify(exactly = 1) { tabsManager.reOrderTab(any(), match { it.taskId == 12 }) }
    verify(exactly = 0) { tabsManager.reOrderTab(any(), match { it.taskId == 11 }) }
    composeRule.onAllNodesWithTag("tab-close")[1].performClick()
    verify(exactly = 1) { tabsManager.finishTab(any(), match { it.taskId == 12 }) }
    verify(exactly = 0) { tabsManager.finishTab(any(), match { it.taskId == 11 }) }
  }

  @Test
  fun closeAllAsksFirst() {
    show()
    composeRule.onNodeWithTag("tabs-close-all").performClick()
    composeRule.onNodeWithText("Are you sure?").assertExists()
    coVerify(exactly = 0) { tabsManager.closeAllTabs() }
    composeRule.onNodeWithTag("close-all-confirm").performClick()
    composeRule.waitForIdle()
    coVerify(exactly = 1) { tabsManager.closeAllTabs() }
  }

  @Test
  fun noOpenTabsShowsTheEmptyState() {
    show(open = emptyList())
    composeRule.onNodeWithText("No tabs open").assertExists()
    composeRule.onNodeWithTag("tabs-close-all").assertDoesNotExist()
  }

  @Test
  fun rowsShowTheOldTypeLabels() {
    show()
    composeRule.onNodeWithText("Custom Tab", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithText("example.com/?t=a", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithText("Article mode", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithText("example.org/?t=b", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithText("Custom Tab · https://example.com/?t=a", substring = true, useUnmergedTree = true).assertDoesNotExist()
    composeRule.onNodeWithText("https://", substring = true, useUnmergedTree = true).assertDoesNotExist()
  }

  @Test
  fun theListReloadsWhenTheScreenComesBack() {
    show()
    coVerify(exactly = 1) { tabsManager.getActiveTabs() }
    composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
    composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    composeRule.waitForIdle()
    coVerify(exactly = 2) { tabsManager.getActiveTabs() }
  }
}
