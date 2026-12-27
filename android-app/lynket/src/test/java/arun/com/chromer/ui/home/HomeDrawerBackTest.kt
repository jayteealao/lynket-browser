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
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.extenstions.StringResource
import arun.com.chromer.home.CustomTabProviderInfo
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.util.appicon.ApplicationIcon
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Back with the drawer open, or still opening, closes the drawer and keeps the person on home; with
 * the drawer open the sheet follows the back gesture while it is held.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class HomeDrawerBackTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val chrome = CustomTabProviderInfo(
    iconUri = ApplicationIcon.createUri("com.android.chrome"),
    providerDescription = StringResource(R.string.tab_provider_status_message_home, listOf("Chrome")),
    providerReason = StringResource(0),
  )

  @Test
  fun backWithTheDrawerOpenClosesTheDrawerAndNotTheScreen() {
    lateinit var drawerState: DrawerState
    composeRule.setContent {
      drawerState = rememberDrawerState(DrawerValue.Open)
      ChromerTheme {
        HomeScreenContent(
          state = HomeContentState(recents = emptyList(), providerInfo = chrome),
          actions = HomeActions(),
          drawerState = drawerState,
        )
      }
    }
    composeRule.waitForIdle()
    assertThat(drawerState.isOpen).isTrue()

    composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
    composeRule.waitForIdle()

    assertThat(drawerState.isClosed).isTrue()
    assertThat(composeRule.activity.isFinishing).isFalse()
  }

  private fun showHome(initial: DrawerValue): Pair<DrawerState, CoroutineScope> {
    lateinit var drawerState: DrawerState
    lateinit var scope: CoroutineScope
    composeRule.setContent {
      drawerState = rememberDrawerState(initial)
      scope = rememberCoroutineScope()
      ChromerTheme {
        HomeScreenContent(
          state = HomeContentState(recents = emptyList(), providerInfo = chrome),
          actions = HomeActions(),
          drawerState = drawerState,
        )
      }
    }
    composeRule.waitForIdle()
    return drawerState to scope
  }

  private val dispatcher get() = composeRule.activity.onBackPressedDispatcher

  @Test
  fun backWhileTheDrawerOpensClosesTheDrawerAndNotTheScreen() {
    val (drawerState, scope) = showHome(DrawerValue.Closed)
    composeRule.mainClock.autoAdvance = false
    composeRule.runOnUiThread { scope.launch { drawerState.open() } }
    composeRule.mainClock.advanceTimeBy(50)
    assertThat(drawerState.targetValue).isEqualTo(DrawerValue.Open)
    assertThat(drawerState.isOpen).isFalse()

    composeRule.runOnUiThread { dispatcher.onBackPressed() }
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()

    assertThat(drawerState.isClosed).isTrue()
    assertThat(composeRule.activity.isFinishing).isFalse()
  }

  @Test
  fun heldBackGestureMovesTheOpenSheetAndReleaseClosesIt() {
    val (drawerState, _) = showHome(DrawerValue.Open)
    val item = composeRule.onNodeWithTag("drawer-item-Home", useUnmergedTree = true)
    val settled = item.getBoundsInRoot()

    composeRule.mainClock.autoAdvance = false
    composeRule.runOnUiThread {
      dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
      dispatcher.dispatchOnBackProgressed(BackEventCompat(100f, 0f, 0.5f, BackEventCompat.EDGE_LEFT))
    }
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.mainClock.advanceTimeByFrame()
    assertThat(item.getBoundsInRoot()).isNotEqualTo(settled)

    composeRule.runOnUiThread { dispatcher.onBackPressed() }
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()

    assertThat(drawerState.isClosed).isTrue()
    assertThat(composeRule.activity.isFinishing).isFalse()
  }

  @Test
  fun cancelledBackGestureLeavesTheDrawerOpen() {
    val (drawerState, _) = showHome(DrawerValue.Open)
    composeRule.runOnUiThread {
      dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
      dispatcher.dispatchOnBackProgressed(BackEventCompat(100f, 0f, 0.5f, BackEventCompat.EDGE_LEFT))
      dispatcher.dispatchOnBackCancelled()
    }
    composeRule.waitForIdle()

    assertThat(drawerState.isOpen).isTrue()
    assertThat(composeRule.activity.isFinishing).isFalse()
  }
}
