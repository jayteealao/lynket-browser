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

package arun.com.chromer.ui.browser

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.browsing.article.ArticleActivity
import arun.com.chromer.browsing.webview.WebViewActivity
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.tabs.isMarkedIncognito
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.navigation.LynketEntries
import arun.com.chromer.ui.navigation.LynketKey
import arun.com.chromer.ui.navigation.LynketNavDisplay
import arun.com.chromer.ui.navigation.LynketNavigator
import arun.com.chromer.ui.theme.ChromerTheme
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAppTask

/**
 * A link opened inside Lynket (the Browser and Article keys of the back stack) goes through the one
 * place that decides how links open, so the person's settings apply to it: Web View mode, article
 * mode, full incognito and an open tab of the page. Before, the Browser key always started a
 * Custom Tab and the Article key always the reader.
 */
@HiltAndroidTest
class BrowserIntentTest : LynketRobolectricSuite() {

  @get:Rule(order = 1)
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val url = "https://example.com/page"

  private val fakes = LynketEntries(
    home = { Text("fake home") },
    history = {},
    tabs = {},
    intro = {},
    changelog = {},
  )

  @Before
  fun slideOver() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
  }

  /** Pushes [key] over home and returns the navigator. */
  private fun open(key: LynketKey): LynketNavigator {
    val navigator = LynketNavigator(mutableStateListOf(LynketKey.Home))
    composeRule.setContent { ChromerTheme { LynketNavDisplay(navigator = navigator, entries = fakes) } }
    composeRule.waitForIdle()
    val shadow = shadowOf(composeRule.activity)
    while (shadow.peekNextStartedActivity() != null) shadow.nextStartedActivity
    composeRule.runOnUiThread { navigator.navigate(key) }
    composeRule.waitForIdle()
    return navigator
  }

  /** The tab opens from a background thread, so wait for it (bounded). */
  private fun startedWithin(timeoutMs: Long = 3_000): Intent? {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      shadowOf(composeRule.activity).nextStartedActivity?.let { return it }
      Thread.sleep(10)
    }
    return null
  }

  @Test
  fun webViewModeOpensTheLinkInTheWebView() {
    preferences.useWebView(true)

    open(LynketKey.Browser(url))

    val started = startedWithin()
    assertThat(started?.component?.className).isEqualTo(WebViewActivity::class.java.name)
    assertThat(started?.dataString).isEqualTo(url)
  }

  @Test
  fun articleModeOpensTheLinkInTheReader() {
    preferences.articleMode(true)

    open(LynketKey.Browser(url))

    val started = startedWithin()
    assertThat(started?.component?.className).isEqualTo(ArticleActivity::class.java.name)
    assertThat(started?.dataString).isEqualTo(url)
  }

  @Test
  fun fullIncognitoModeOpensTheLinkIncognito() {
    preferences.fullIncognitoMode(true)

    open(LynketKey.Browser(url))

    val started = startedWithin()
    assertThat(started?.dataString).isEqualTo(url)
    assertThat(started?.isMarkedIncognito()).isTrue()
  }

  @Test
  fun aNormalLinkIsNotIncognito() {
    open(LynketKey.Browser(url))

    assertThat(startedWithin()?.isMarkedIncognito()).isFalse()
  }

  @Test
  fun anOpenTabOfThePageComesForwardAndNothingStarts() {
    val task = ShadowAppTask.newInstance().also {
      shadowOf(it).setTaskInfo(
        ActivityManager.RecentTaskInfo().apply {
          taskId = 71
          baseIntent = Intent(application, WebViewActivity::class.java).setData(Uri.parse(url))
        }
      )
    }
    shadowOf(application.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))

    open(LynketKey.Browser(url))

    assertThat(startedWithin(1_000)).isNull()
    assertThat(shadowOf(task).hasMovedToFront()).isTrue()
  }

  @Test
  fun theArticleKeyOpensTheReader() {
    open(LynketKey.Article(url))

    val started = startedWithin()
    assertThat(started?.component?.className).isEqualTo(ArticleActivity::class.java.name)
    assertThat(started?.dataString).isEqualTo(url)
  }

  @Test
  fun theBrowserKeyLeavesTheBackStack() {
    val navigator = open(LynketKey.Browser(url))

    startedWithin()
    composeRule.waitForIdle()
    assertThat(navigator.backStack).containsExactly(LynketKey.Home)
  }
}
