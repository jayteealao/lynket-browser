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

package arun.com.chromer.ui.components

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.history.HistoryListItem
import arun.com.chromer.history.HistoryUiState
import arun.com.chromer.tabs.ui.TabsUiState
import arun.com.chromer.ui.about.AboutContent
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.history.HistoryActions
import arun.com.chromer.ui.history.HistoryContent
import arun.com.chromer.ui.history.TEST_NOW
import arun.com.chromer.ui.history.TEST_ZONE
import arun.com.chromer.ui.tabs.TabsActions
import arun.com.chromer.ui.tabs.TabsContent
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.tips.TipsContent
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The title of each titled screen is one heading, so a screen reader can move to it by heading. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenTitleHeadingTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private fun assertOneHeading(title: Int, content: @Composable () -> Unit) {
    composeRule.setContent { ChromerTheme { content() } }
    composeRule.waitForIdle()
    val text = composeRule.activity.getString(title)
    composeRule.onAllNodes(isHeading() and hasText(text)).assertCountEquals(1)
  }

  @Test
  fun historyTitleIsAHeading() = assertOneHeading(R.string.title_history) {
    HistoryContent(
      state = HistoryUiState(),
      items = flowOf(PagingData.empty<HistoryListItem>()).collectAsLazyPagingItems(),
      providerName = "Chrome",
      actions = HistoryActions(),
      now = TEST_NOW,
      timeZone = TEST_ZONE,
    )
  }

  @Test
  fun tabsTitleIsAHeading() = assertOneHeading(R.string.title_tabs) {
    TabsContent(TabsUiState.Loaded(emptyList()), closeIcon = true, actions = TabsActions())
  }

  @Test
  fun aboutTitleIsAHeading() = assertOneHeading(R.string.about) {
    AboutContent(onBack = {}, onRow = {})
  }

  @Test
  fun tipsTitleIsAHeading() = assertOneHeading(R.string.tips) {
    TipsContent(onClose = {})
  }
}
