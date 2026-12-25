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

package arun.com.chromer.tabs.ui

import android.content.Context
import arun.com.chromer.data.website.WebsiteRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.home.MainDispatcherRule
import arun.com.chromer.tabs.CUSTOM_TAB
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.tabs.TabsManager.Tab
import arun.com.chromer.tabs.WEB_VIEW
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The Tabs view model: loading with stored sites, reorder only on tap, close, close all. */
@OptIn(ExperimentalCoroutinesApi::class)
class ModernTabsViewModelTest {

  private val dispatcher = StandardTestDispatcher()

  @get:Rule
  val mainDispatcherRule = MainDispatcherRule(dispatcher)

  private val tabsManager = mockk<TabsManager>(relaxed = true)
  private val websites = mockk<WebsiteRepository>()
  private val context = mockk<Context>()

  private val custom = Tab("https://example.com/?t=a", CUSTOM_TAB)
  private val webView = Tab("https://example.org/?t=b", WEB_VIEW)

  @Before
  fun setUp() {
    coEvery { tabsManager.getActiveTabs() } returns listOf(custom, webView)
    every { websites.getWebsiteWithoutSaving(custom.url) } returns flowOf(Website("Example", custom.url, null, null, null, null, false, 0, 1))
    every { websites.getWebsiteWithoutSaving(webView.url) } returns flow { throw IllegalStateException("not stored") }
  }

  private fun viewModel() = ModernTabsViewModel(tabsManager, websites)

  @Test
  fun startsLoadingUntilAsked() {
    assertThat(viewModel().uiState.value).isEqualTo(TabsUiState.Loading)
  }

  @Test
  fun loadsTabsWithTheirStoredSites() = runTest(dispatcher) {
    val vm = viewModel()
    vm.load()
    advanceUntilIdle()
    val state = vm.uiState.value as TabsUiState.Loaded
    assertThat(state.tabs.map { it.url }).containsExactly(custom.url, webView.url).inOrder()
    assertThat(state.tabs[0].website?.title).isEqualTo("Example")
    assertThat(state.tabs[1].website).isNull()
  }

  @Test
  fun aFailedLoadShowsTheError() = runTest(dispatcher) {
    coEvery { tabsManager.getActiveTabs() } throws IllegalStateException("no tasks")
    val vm = viewModel()
    vm.load()
    advanceUntilIdle()
    assertThat(vm.uiState.value).isEqualTo(TabsUiState.Error("no tasks"))
  }

  @Test
  fun openingATabOnlyReordersIt() = runTest(dispatcher) {
    every { tabsManager.reOrderTab(any(), any()) } returns true
    val vm = viewModel()
    vm.open(context, webView)
    advanceUntilIdle()
    verify { tabsManager.reOrderTab(context, webView) }
    verify(exactly = 0) { tabsManager.openUrl(any(), any(), any(), any(), any(), any(), any(), any()) }
    verify(exactly = 0) { tabsManager.openBrowsingTab(any(), any(), any(), any(), any(), any(), any()) }
    coVerify(exactly = 0) { tabsManager.getActiveTabs() }
  }

  @Test
  fun aTabWithNoTaskReloadsTheList() = runTest(dispatcher) {
    every { tabsManager.reOrderTab(any(), any()) } returns false
    val vm = viewModel()
    vm.open(context, custom)
    advanceUntilIdle()
    coVerify(exactly = 1) { tabsManager.getActiveTabs() }
    verify(exactly = 0) { tabsManager.openUrl(any(), any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun closingATabFinishesItsTaskAndReloads() = runTest(dispatcher) {
    val vm = viewModel()
    vm.close(context, custom)
    advanceUntilIdle()
    verify { tabsManager.finishTab(context, custom) }
    coVerify(exactly = 1) { tabsManager.getActiveTabs() }
  }

  @Test
  fun twoTabsOfOneAddressReadItsSiteOnceAndActOnTheirOwnTask() = runTest(dispatcher) {
    val first = Tab(custom.url, CUSTOM_TAB, taskId = 11)
    val second = Tab(custom.url, CUSTOM_TAB, taskId = 12)
    coEvery { tabsManager.getActiveTabs() } returns listOf(first, second)
    every { tabsManager.reOrderTab(any(), any()) } returns true
    val vm = viewModel()
    vm.load()
    advanceUntilIdle()
    val state = vm.uiState.value as TabsUiState.Loaded
    assertThat(state.tabs.map { it.taskId }).containsExactly(11, 12).inOrder()
    assertThat(state.tabs.map { it.website?.title }).containsExactly("Example", "Example")
    verify(exactly = 1) { websites.getWebsiteWithoutSaving(custom.url) }

    vm.open(context, state.tabs[1])
    vm.close(context, state.tabs[1])
    advanceUntilIdle()
    verify(exactly = 1) { tabsManager.reOrderTab(context, match { it.taskId == 12 }) }
    verify(exactly = 1) { tabsManager.finishTab(context, match { it.taskId == 12 }) }
    verify(exactly = 0) { tabsManager.reOrderTab(any(), match { it.taskId == 11 }) }
    verify(exactly = 0) { tabsManager.finishTab(any(), match { it.taskId == 11 }) }
  }

  @Test
  fun closeAllAsksThenClosesEveryTab() = runTest(dispatcher) {
    val vm = viewModel()
    vm.load()
    advanceUntilIdle()
    vm.requestCloseAll()
    assertThat((vm.uiState.value as TabsUiState.Loaded).confirmCloseAll).isTrue()
    coVerify(exactly = 0) { tabsManager.closeAllTabs() }
    coEvery { tabsManager.getActiveTabs() } returns emptyList()
    vm.confirmCloseAll()
    advanceUntilIdle()
    coVerify(exactly = 1) { tabsManager.closeAllTabs() }
    assertThat(vm.uiState.value).isEqualTo(TabsUiState.Loaded(emptyList()))
  }

  @Test
  fun closeAllCanBeCancelled() = runTest(dispatcher) {
    val vm = viewModel()
    vm.load()
    advanceUntilIdle()
    vm.requestCloseAll()
    vm.dismissCloseAll()
    assertThat((vm.uiState.value as TabsUiState.Loaded).confirmCloseAll).isFalse()
    coVerify(exactly = 0) { tabsManager.closeAllTabs() }
  }

  @Test
  fun cancelledLoadLeavesStateUnchanged() = runTest(dispatcher) {
    coEvery { tabsManager.getActiveTabs() } coAnswers { awaitCancellation() }
    val vm = viewModel()
    vm.load()
    advanceUntilIdle()
    vm.viewModelScope.cancel()
    advanceUntilIdle()
    assertThat(vm.uiState.value).isEqualTo(TabsUiState.Loading)
  }

  @Test
  fun cancelledSiteLookupLeavesStateUnchanged() = runTest(dispatcher) {
    every { websites.getWebsiteWithoutSaving(custom.url) } returns flow { awaitCancellation() }
    val vm = viewModel()
    vm.load()
    runCurrent()
    vm.viewModelScope.cancel()
    advanceUntilIdle()
    assertThat(vm.uiState.value).isEqualTo(TabsUiState.Loading)
  }

  @Test
  fun aSlowSiteDoesNotHoldTheListBack() = runTest(dispatcher) {
    val slow = CompletableDeferred<Website>()
    every { websites.getWebsiteWithoutSaving(custom.url) } returns flow { emit(slow.await()) }
    every { websites.getWebsiteWithoutSaving(webView.url) } returns flowOf(Website("Quick", webView.url, null, null, null, null, false, 0, 1))
    val vm = viewModel()
    vm.load()
    advanceTimeBy(301)

    val shown = vm.uiState.value as TabsUiState.Loaded
    assertThat(shown.refreshing).isFalse()
    assertThat(shown.tabs.map { it.website?.title }).containsExactly(null, "Quick").inOrder()

    vm.requestCloseAll()
    slow.complete(Website("Slow", custom.url, null, null, null, null, false, 0, 1))
    advanceUntilIdle()

    val filled = vm.uiState.value as TabsUiState.Loaded
    assertThat(filled.tabs.map { it.website?.title }).containsExactly("Slow", "Quick").inOrder()
    assertThat(filled.confirmCloseAll).isTrue()
  }

  @Test
  fun aReloadKeepsTheKnownSiteOfATabWhileItIsReadAgain() = runTest(dispatcher) {
    val vm = viewModel()
    vm.load()
    advanceUntilIdle()
    every { websites.getWebsiteWithoutSaving(custom.url) } returns flow { awaitCancellation() }

    vm.load()
    advanceUntilIdle()

    val state = vm.uiState.value as TabsUiState.Loaded
    assertThat(state.refreshing).isFalse()
    assertThat(state.tabs[0].website?.title).isEqualTo("Example")
    vm.viewModelScope.cancel()
  }

  @Test
  fun aFailedReadKeepsTheKnownSiteOfATab() = runTest(dispatcher) {
    val vm = viewModel()
    vm.load()
    advanceUntilIdle()
    every { websites.getWebsiteWithoutSaving(custom.url) } returns flowOf(Website(custom.url)) // what a failed read gives

    vm.load()
    advanceUntilIdle()

    assertThat((vm.uiState.value as TabsUiState.Loaded).tabs[0].website?.title).isEqualTo("Example")
  }

  @Test
  fun aSlowSiteOfAnOlderLoadNeverBringsAClosedTabBack() = runTest(dispatcher) {
    val slow = CompletableDeferred<Website>()
    every { websites.getWebsiteWithoutSaving(custom.url) } returns flow { emit(slow.await()) }
    val vm = viewModel()
    vm.load()
    advanceTimeBy(301)
    coEvery { tabsManager.getActiveTabs() } returns listOf(webView)
    vm.load()
    advanceUntilIdle()

    slow.complete(Website("Slow", custom.url, null, null, null, null, false, 0, 1))
    advanceUntilIdle()

    assertThat((vm.uiState.value as TabsUiState.Loaded).tabs.map { it.url }).containsExactly(webView.url)
  }

  @Test
  fun manyTabsReadOnlySomeSitesAtATime() = runTest(dispatcher) {
    val many = List(40) { Tab("https://example.com/?t=$it", CUSTOM_TAB) }
    var reading = 0
    var most = 0
    coEvery { tabsManager.getActiveTabs() } returns many
    every { websites.getWebsiteWithoutSaving(any()) } answers {
      val url = firstArg<String>()
      flow {
        most = maxOf(most, ++reading)
        delay(1_000)
        reading--
        emit(Website("Page of $url", url, null, null, null, null, false, 0, 1))
      }
    }
    val vm = viewModel()
    vm.load()
    advanceUntilIdle()

    assertThat(most).isAtMost(16)
    assertThat((vm.uiState.value as TabsUiState.Loaded).tabs.map { it.website?.title }).doesNotContain(null)
  }
}
