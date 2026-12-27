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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.browsing.menu.ActionButton
import arun.com.chromer.browsing.menu.BrowsingScreen
import arun.com.chromer.browsing.menu.browsingBottomBarItems
import arun.com.chromer.browsing.menu.browsingMenuItems
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.webview.WebViewBarsState
import arun.com.chromer.ui.webview.WebViewPage
import arun.com.chromer.ui.webview.WebViewScreen
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The web view's bars after a part-way scroll and the rest delay: the top bar comes to rest whole,
 * shown near the top of the page and hidden far down it, never half-way.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = SETTLE_PHONE)
class WebViewBarsSettleGoldenTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val context = ApplicationProvider.getApplicationContext<Application>()
  private val text = { id: Int -> context.getString(id) }

  /** Scrolls a 3000 px page to each of [steps] (shares of the top bar's height) and captures it at rest. */
  private fun captureAfter(vararg steps: Float, rest: Boolean = true) {
    val bars = WebViewBarsState()
    composeRule.setContent {
      ChromerTheme {
        WebViewScreen(
          page = WebViewPage("Android 17 brings resizable apps everywhere", "https://www.theverge.com/2026/10/android-17", 100),
          toolbarColour = Color(0xFF3F51B5),
          menuItems = browsingMenuItems(BrowsingScreen.WebView, true, ActionButton(text(R.string.share), iconRes = R.drawable.ic_share_24dp), null, text),
          bottomBarItems = browsingBottomBarItems(BrowsingScreen.WebView, true, text),
          bars = bars,
          onClose = {},
          onMenuItem = {},
        ) { modifier ->
          val blockHeight = with(LocalDensity.current) { 300.toDp() }
          Box(modifier.background(Color.White)) {
            Column {
              repeat(10) { index ->
                Box(Modifier.fillMaxWidth().height(blockHeight).background(if (index % 2 == 0) Color(0xFFE8EAF6) else Color.White)) {
                  Text("Paragraph ${index + 1}", Modifier.padding(16.dp), color = Color.Black)
                }
              }
            }
          }
        }
      }
    }
    composeRule.waitForIdle()
    // Before the rest delay the bar stays part-way: the clock only moves when the test moves it.
    if (!rest) composeRule.mainClock.autoAdvance = false
    var height = 0f
    composeRule.runOnIdle { height = -bars.top.heightOffsetLimit }
    var y = 0
    steps.forEach { share ->
      val next = (share * height).toInt()
      composeRule.runOnIdle { bars.onPageScroll(next, y) }
      y = next
    }
    if (rest) {
      composeRule.mainClock.advanceTimeBy(1_000)
      composeRule.waitForIdle()
    } else {
      composeRule.mainClock.advanceTimeByFrame()
    }
    composeRule.onRoot().captureRoboImage()
  }

  @Test
  fun shownNearTheTop() = captureAfter(0.8f)

  @Test
  fun hiddenFarDownThePage() = captureAfter(3f, 2.6f)

  /** The bar half collapsed with the page still moving: the page reaches the bottom bar, no strip opens. */
  @Test
  fun halfCollapsedWhileScrolling() = captureAfter(0.5f, rest = false)
}

private const val SETTLE_PHONE = "w411dp-h891dp-xxhdpi"
