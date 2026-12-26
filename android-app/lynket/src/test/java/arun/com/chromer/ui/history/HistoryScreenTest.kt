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

import arun.com.chromer.history.HistoryListItem
import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.data.history.ModernHistoryRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.history.HistoryDialog
import arun.com.chromer.history.HistoryUiState
import arun.com.chromer.history.ModernHistoryViewModel
import arun.com.chromer.settings.Preferences
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import arun.com.chromer.util.events.Event
import arun.com.chromer.util.events.EventBus
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import androidx.paging.cachedIn
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit
import arun.com.chromer.util.TestClock
import arun.com.chromer.util.setMillis
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import java.util.TimeZone

/**
 * The History screen with fakes: the old controls in their order, the empty, loading and error
 * states, the two switches, remove with undo, delete all with its count, search and opening a row.
 */
@RunWith(AndroidJUnit4::class)
// A phone-sized window: the default Robolectric screen is too short for the switches and the first day.
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class HistoryScreenTest {

  @get:Rule(order = 0)
  val uiDispatcherReset = UiDispatcherResetRule()

  @get:Rule(order = 1)
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val log = mutableListOf<String>()

  private val actions = HistoryActions(
    onHistoryEnabled = { log += "history:$it" },
    onIncognito = { log += "incognito:$it" },
    onOpen = { log += "open:${it.url}" },
    onOpenAmp = { log += "amp:${it.url}" },
    onDelete = { log += "delete:${it.url}" },
    onToggleBookmark = { log += "bookmark:${it.url}" },
    onClearAll = { log += "clear" },
    onConfirmClearAll = { log += "confirm" },
    onDismissDialog = { log += "dismiss" },
  )

  private fun show(data: Flow<PagingData<HistoryListItem>>, state: HistoryUiState = HistoryUiState()) {
    composeRule.setContent {
      ChromerTheme(themeMode = ThemeMode.Light) {
        HistoryContent(
          state = state,
          items = data.collectAsLazyPagingItems(),
          providerName = "Chrome",
          actions = actions,
          now = TEST_NOW,
          timeZone = TEST_ZONE,
        )
      }
    }
    composeRule.waitForIdle()
  }

  private fun top(tag: String) = composeRule.onAllNodesWithTag(tag).onFirst().getBoundsInRoot().top

  @Test
  fun theOldControlsKeepTheirOrder() {
    show(flowOf(loaded(testSites)))
    val history = top("history-switch")
    val incognito = top("incognito-switch")
    val firstDay = top("history-day")
    val firstRow = top("history-row")
    assertThat(history).isLessThan(incognito)
    assertThat(incognito).isLessThan(firstDay)
    assertThat(firstDay).isLessThan(firstRow)
    composeRule.onNodeWithTag("history-clear-all").assertExists()
    composeRule.onNodeWithText("Today").assertExists()
    composeRule.onNodeWithText("Yesterday").assertExists()
    composeRule.onNodeWithText("seed.example/page-001").assertExists()
    composeRule.onNodeWithText("https://seed.example/page-001").assertDoesNotExist()
    composeRule.onAllNodesWithTag("history-amp").assertCountEquals(1)
  }

  @Test
  fun anUntitledPageIsTitledByItsHostAndNeverShowsItsUrl() {
    show(flowOf(loaded(listOf(Website(null, "https://github.com/", null, null, null, null, false, TEST_NOW - 3_600_000L, 1)))))
    composeRule.onNodeWithTag("history-address", useUnmergedTree = true).assertTextEquals("github.com")
    composeRule.onAllNodesWithText("github.com", useUnmergedTree = true).assertCountEquals(2)
    composeRule.onNodeWithText("https://github.com/", substring = true, useUnmergedTree = true).assertDoesNotExist()
  }

  @Test
  fun anEmptyHistoryShowsTheEmptyStateAndNoDeleteButton() {
    show(flowOf(loaded(emptyList())))
    composeRule.onNodeWithText("No history yet").assertExists()
    composeRule.onNodeWithTag("history-clear-all").assertDoesNotExist()
    composeRule.onNodeWithTag("history-switch").assertExists()
  }

  @Test
  fun aSlowLoadShowsTheSkeleton() {
    show(flowOf(withRefresh(LoadState.Loading)))
    composeRule.onNodeWithTag("loading-list").assertExists()
    composeRule.onNodeWithText("No history yet").assertDoesNotExist()
  }

  @Test
  fun aFailedLoadOffersRetry() {
    show(flowOf(withRefresh(LoadState.Error(IllegalStateException("disk")))))
    composeRule.onNodeWithTag("error-state").assertExists()
    composeRule.onNodeWithText("Retry").assertExists()
  }

  @Test
  fun theSwitchesShowTheirStateAndReportTaps() {
    show(flowOf(loaded(testSites)), HistoryUiState(historyEnabled = true, incognito = false))
    composeRule.onNodeWithTag("history-switch").assertIsOn()
    composeRule.onNodeWithTag("incognito-switch").assertIsOff()
    composeRule.onNodeWithTag("history-switch").performClick()
    composeRule.onNodeWithTag("incognito-switch").performClick()
    assertThat(log).containsExactly("history:false", "incognito:true").inOrder()
  }

  @Test
  fun aSidewaysSwipeRemovesTheRow() {
    show(flowOf(loaded(testSites)))
    composeRule.onAllNodesWithTag("history-row").onFirst().performTouchInput { swipeLeft() }
    composeRule.waitForIdle()
    assertThat(log).contains("delete:https://seed.example/page-001")
  }

  private val threeSites = listOf(site(1, 1), site(2, 2), site(3, 3))

  private fun showRows(data: MutableStateFlow<PagingData<HistoryListItem>>, restoration: StateRestorationTester? = null) {
    val content: @Composable () -> Unit = {
      ChromerTheme(themeMode = ThemeMode.Light) {
        HistoryContent(HistoryUiState(), data.collectAsLazyPagingItems(), "Chrome", actions, now = TEST_NOW, timeZone = TEST_ZONE)
      }
    }
    if (restoration != null) restoration.setContent(content) else composeRule.setContent(content)
    composeRule.waitForIdle()
  }

  private fun deletes(n: Int) = log.count { it == "delete:https://seed.example/page-%03d".format(n) }

  /** Undo puts a swiped row back under the same key: it must come back settled, not be removed again. */
  @Test
  fun aRowThatComesBackAfterASwipeStays() {
    val data = MutableStateFlow(loaded(threeSites))
    showRows(data)
    composeRule.onAllNodesWithTag("history-row")[1].performTouchInput { swipeLeft() }
    composeRule.waitForIdle()
    assertThat(deletes(2)).isEqualTo(1)

    data.value = loaded(threeSites - threeSites[1])
    composeRule.waitForIdle()
    data.value = loaded(threeSites)
    composeRule.waitForIdle()

    composeRule.onNodeWithText("Seed page 002").assertIsDisplayed()
    assertThat(deletes(2)).isEqualTo(1)
  }

  /** The same across a rotation while the row is away (the saved state of the screen is restored). */
  @Test
  fun aRowThatComesBackAfterASwipeAndARotationStays() {
    val data = MutableStateFlow(loaded(threeSites))
    val restoration = StateRestorationTester(composeRule)
    showRows(data, restoration)
    composeRule.onAllNodesWithTag("history-row")[1].performTouchInput { swipeLeft() }
    composeRule.waitForIdle()
    data.value = loaded(threeSites - threeSites[1])
    composeRule.waitForIdle()

    restoration.emulateSavedInstanceStateRestore()
    data.value = loaded(threeSites)
    composeRule.waitForIdle()

    composeRule.onNodeWithText("Seed page 002").assertIsDisplayed()
    assertThat(deletes(2)).isEqualTo(1)
  }

  @Test
  fun theRowMenuBookmarksAndRemoves() {
    show(flowOf(loaded(testSites)))
    composeRule.onAllNodesWithTag("history-row-menu").onFirst().performClick()
    composeRule.onNodeWithTag("history-menu-bookmark").performClick()
    composeRule.onAllNodesWithTag("history-row-menu").onFirst().performClick()
    composeRule.onNodeWithTag("history-menu-remove").performClick()
    assertThat(log).containsExactly("bookmark:https://seed.example/page-001", "delete:https://seed.example/page-001").inOrder()
  }

  @Test
  fun deleteAllAsksFirst() {
    show(flowOf(loaded(testSites)), HistoryUiState(dialog = HistoryDialog.ClearConfirm))
    composeRule.onNodeWithText("Are you sure?").assertExists()
    composeRule.onNodeWithText("Yes, delete").performClick()
    assertThat(log).containsExactly("confirm")
  }

  @Test
  fun aSearchWithNoMatchSaysSo() {
    show(flowOf(loaded(emptyList())), HistoryUiState(searchOpen = true, query = "zebra"))
    composeRule.onNodeWithTag("history-search").assertExists()
    composeRule.onNodeWithTag("history-no-match").assertExists()
    composeRule.onNodeWithText("No history matches \"zebra\"").assertExists()
  }

  /** Pages cached as the view model caches them, so a screen built again gets its rows at once. */
  private val pagingScope = MainScope()
  private val longHistory = flowOf(loaded((1..40).map { site(it, it.toLong()) })).cachedIn(pagingScope)

  @After
  fun stopPaging() = pagingScope.cancel()

  @Composable
  private fun LongHistory(state: HistoryUiState) {
    ChromerTheme(themeMode = ThemeMode.Light) {
      HistoryContent(
        state = state,
        items = longHistory.collectAsLazyPagingItems(),
        providerName = "Chrome",
        actions = actions,
        now = TEST_NOW,
        timeZone = TEST_ZONE,
      )
    }
  }

  @Test
  fun aScreenBuiltAgainWithSearchOpenKeepsItsPlace() {
    val restoration = StateRestorationTester(composeRule)
    restoration.setContent { LongHistory(HistoryUiState(searchOpen = true)) }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history-list").performScrollToNode(hasText("Seed page 035"))
    composeRule.onNodeWithText("Seed page 035").assertIsDisplayed()

    restoration.emulateSavedInstanceStateRestore()
    composeRule.waitForIdle()

    composeRule.onNodeWithText("Seed page 035").assertIsDisplayed()
    composeRule.onNodeWithTag("history-search").assertDoesNotExist()
  }

  @Test
  fun openingSearchStillBringsTheFieldIntoView() {
    var state by mutableStateOf(HistoryUiState())
    composeRule.setContent { LongHistory(state) }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history-list").performScrollToNode(hasText("Seed page 035"))
    state = HistoryUiState(searchOpen = true)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("history-search").assertIsDisplayed()
  }

  // With the view model: the effects that need the store, the browsing path or the snackbar.

  private val repository = mockk<ModernHistoryRepository>(relaxed = true)
  private val preferences = mockk<Preferences>(relaxed = true)
  private val tabsManager = mockk<TabsManager>(relaxed = true)
  private val eventBus = mockk<EventBus>(relaxed = true)
  private val preferencesRepository = mockk<UserPreferencesRepository>(relaxed = true)

  private fun showWithViewModel(): ModernHistoryViewModel {
    every { preferences.historyDisabled() } returns false
    every { preferences.fullIncognitoMode() } returns false
    every { preferences.customTabPackage() } returns null
    every { repository.getPagedHistory() } returns flowOf(PagingData.from(testSites))
    every { repository.getPagedSearch(any()) } answers {
      val q = firstArg<String>()
      flowOf(PagingData.from(testSites.filter { it.title!!.contains(q, ignoreCase = true) }))
    }
    val viewModel = ModernHistoryViewModel(repository, preferences, preferencesRepository, eventBus, tabsManager, TestClock(TEST_NOW))
    composeRule.setContent { ChromerTheme(themeMode = ThemeMode.Light) { HistoryScreen(onBack = {}, viewModel = viewModel) } }
    composeRule.waitForIdle()
    return viewModel
  }

  @Test
  fun deleteAllShowsHowManyRowsWentAway() {
    coEvery { repository.deleteAll() } returns 6
    showWithViewModel()
    composeRule.onNodeWithTag("history-clear-all").performClick()
    composeRule.onNodeWithTag("clear-confirm").performClick()
    composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText("6 items deleted.")).fetchSemanticsNodes().isNotEmpty() }
    coVerify { repository.deleteAll() }
  }

  @Test
  fun undoPutsARemovedRowBack() {
    coEvery { repository.delete(any()) } returns true
    coEvery { repository.restore(any()) } returns true
    showWithViewModel()
    composeRule.onAllNodesWithTag("history-row-menu").onFirst().performClick()
    composeRule.onNodeWithTag("history-menu-remove").performClick()
    composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText("Undo")).fetchSemanticsNodes().isNotEmpty() }
    composeRule.onNodeWithText("Removed from history").assertExists()
    composeRule.onNodeWithText("Undo").performClick()
    composeRule.waitForIdle()
    coVerify { repository.restore(match<Website> { it.url == "https://seed.example/page-001" && it.count == testSites[0].count }) }
  }

  @Test
  fun searchShowsOnlyMatchingRows() {
    showWithViewModel()
    composeRule.onNodeWithTag("history-search-toggle").performClick()
    composeRule.onNodeWithTag("history-search").performTextInput("kotlin")
    // The search waits 300 ms after typing on the main looper, which only moves when advanced.
    ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
    composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("history-row").fetchSemanticsNodes().size == 1 }
    composeRule.onNodeWithText("Kotlin coroutines guide").assertExists()
    verify { repository.getPagedSearch("kotlin") }
  }

  @Test
  fun aRowOpensThroughTheBrowsingPath() {
    showWithViewModel()
    composeRule.onNodeWithText("Compose BOM mapping").performClick()
    verify { tabsManager.openUrl(any(), match { it.url == "https://seed.example/page-001" }, any(), any(), any(), any(), any(), any()) }
    composeRule.onNodeWithTag("history-amp").performClick()
    verify { tabsManager.openUrl(any(), match { it.url == "https://seed.example/amp/page-002" }, any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun incognitoOnExplainsItselfAndChangesTheProvider() {
    showWithViewModel()
    composeRule.onNodeWithTag("history-switch").assertIsOn()
    composeRule.onNodeWithTag("incognito-switch").performClick()
    composeRule.onNodeWithTag("incognito-dialog").assertExists()
    composeRule.waitForIdle()
    verify { eventBus.tryEmit(Event.SettingsEvent.ProviderChanged) }
    coVerify { preferencesRepository.setValues(mapOf(Preferences.FULL_INCOGNITO_MODE to true)) }
    // The History switch keeps its value: nothing is recorded while incognito is on anyway.
    composeRule.onNodeWithTag("history-switch").assertIsOn()
  }

  @Test
  fun theIncognitoTextsSayHowLinksReallyOpen() {
    show(flowOf(loaded(testSites)), HistoryUiState(incognito = true, dialog = HistoryDialog.IncognitoExplanation))
    val explanation = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getString(arun.com.chromer.R.string.full_incognito_mode_explanation)

    assertThat(explanation).contains("private tab")
    assertThat(explanation).doesNotContain("switch to Web View")
    assertThat(composeRule.onAllNodesWithText(explanation, substring = true).fetchSemanticsNodes()).hasSize(2)
    assertThat(composeRule.onAllNodesWithText("switch to Web View", substring = true).fetchSemanticsNodes()).isEmpty()
  }

  @Test
  fun theDayHeadersFollowTheAppClockNotTheDeviceTime() {
    val zone = TimeZone.getDefault()
    TimeZone.setDefault(TEST_ZONE)
    try {
      val dayStart = TEST_NOW - TEST_NOW % DAY_MS
      val visit = Website("Late visit", "https://late.example/", null, null, null, null, false, dayStart + 23 * HOUR_MS + 58 * MINUTE_MS, 1)
      every { preferences.historyDisabled() } returns false
      every { preferences.fullIncognitoMode() } returns false
      every { preferences.customTabPackage() } returns null
      every { repository.getPagedHistory() } returns flowOf(PagingData.from(listOf(visit)))
      val clock = TestClock(dayStart + 23 * HOUR_MS + 59 * MINUTE_MS)
      val viewModel = ModernHistoryViewModel(repository, preferences, preferencesRepository, eventBus, tabsManager, clock)
      var composition by mutableIntStateOf(0)
      composeRule.setContent {
        ChromerTheme(themeMode = ThemeMode.Light) { key(composition) { HistoryScreen(onBack = {}, viewModel = viewModel) } }
      }
      composeRule.waitForIdle()
      composeRule.onNodeWithText("Today").assertExists()
      composeRule.onNodeWithText("Yesterday").assertDoesNotExist()

      clock.setMillis(dayStart + DAY_MS + MINUTE_MS)
      composition++
      composeRule.waitForIdle()

      composeRule.onNodeWithText("Yesterday").assertExists()
      composeRule.onNodeWithText("Today").assertDoesNotExist()
    } finally {
      TimeZone.setDefault(zone)
    }
  }

  private companion object {
    const val MINUTE_MS = 60_000L
    const val HOUR_MS = 60 * MINUTE_MS
    const val DAY_MS = 24 * HOUR_MS
  }
}
