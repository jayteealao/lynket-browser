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

package arun.com.chromer.ui.intro

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Every page dot of the intro shows, whole and clear of the buttons, however narrow the window. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class IntroDotsTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private fun show(fontScale: Float, direction: LayoutDirection = LayoutDirection.Ltr) {
    composeRule.setContent {
      val density = LocalDensity.current.density
      CompositionLocalProvider(
        LocalDensity provides Density(density, fontScale = fontScale),
        LocalLayoutDirection provides direction,
      ) {
        ChromerTheme { IntroContent(onClose = {}, onAction = {}, onSetDefaultBrowser = {}) }
      }
    }
    composeRule.waitForIdle()
  }

  private fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()

  private fun overlaps(a: DpRect, b: DpRect) = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

  private fun assertDotsWholeAndClear() {
    val root = composeRule.onRoot().getBoundsInRoot()
    val dots = bounds("intro-dots")
    // Nine dots: eight of 8 dp and the current one of 24 dp, 6 dp apart.
    assertThat((dots.right - dots.left).value).isAtLeast(136f - 0.5f)
    assertThat(dots.left).isAtLeast(root.left)
    assertThat(dots.right).isAtMost(root.right)
    assertThat(dots.top).isAtLeast(root.top)
    assertThat(dots.bottom).isAtMost(root.bottom)
    assertThat(overlaps(dots, bounds("intro-skip"))).isFalse()
    assertThat(overlaps(dots, bounds("intro-next"))).isFalse()
  }

  @Test
  @Config(qualifiers = "w320dp-h640dp-xxhdpi")
  fun narrowWindowAtDoubleTextShowsEveryDot() {
    show(fontScale = 2f)
    assertDotsWholeAndClear()
  }

  @Test
  @Config(qualifiers = "w320dp-h640dp-xxhdpi")
  fun narrowWindowShowsEveryDot() {
    show(fontScale = 1f)
    assertDotsWholeAndClear()
  }

  @Test
  @Config(qualifiers = "w411dp-h891dp-xxhdpi")
  fun phoneKeepsTheDotsOnTheLineOfNext() {
    show(fontScale = 1f)
    assertDotsWholeAndClear()
    val dots = bounds("intro-dots")
    val next = bounds("intro-next")
    val dotsCentre = (dots.top + dots.bottom) / 2
    val nextCentre = (next.top + next.bottom) / 2
    assertThat(kotlin.math.abs((dotsCentre - nextCentre).value)).isAtMost(1f)
  }

  @Test
  @Config(qualifiers = "w320dp-h640dp-xxhdpi")
  fun rightToLeftMirrorsTheButtonsAndKeepsEveryDot() {
    show(fontScale = 2f, direction = LayoutDirection.Rtl)
    assertDotsWholeAndClear()
    assertThat(bounds("intro-skip").left).isGreaterThan(bounds("intro-next").left)
  }

  @Test
  @Config(qualifiers = "w411dp-h891dp-xxhdpi")
  fun rightToLeftMirrorsTheOneLineBar() {
    show(fontScale = 1f, direction = LayoutDirection.Rtl)
    assertDotsWholeAndClear()
    assertThat(bounds("intro-skip").left).isGreaterThan(bounds("intro-next").left)
  }
}
