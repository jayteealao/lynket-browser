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

package arun.com.chromer.ui.about

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.intro.IntroContent
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.tips.TipsContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** On a tablet, About and Tips cards and the intro text keep their reading width, centred. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ContentWidthLimitTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private fun show(content: @Composable () -> Unit): DpRect {
    composeRule.setContent { ChromerTheme { content() } }
    composeRule.waitForIdle()
    return composeRule.onRoot().getBoundsInRoot()
  }

  private fun node(tag: String): SemanticsNodeInteraction = composeRule.onNodeWithTag(tag, useUnmergedTree = true)

  private fun assertCentredWithin(tag: String, root: DpRect, max: Dp) {
    val bounds = node(tag).getBoundsInRoot()
    assertThat((bounds.right - bounds.left).value).isAtMost(max.value + 0.5f)
    val left = bounds.left - root.left
    val right = root.right - bounds.right
    assertThat(kotlin.math.abs((left - right).value)).isAtMost(1f)
  }

  private fun assertFillsLessPadding(tag: String, root: DpRect, padding: Dp) {
    val bounds = node(tag).getBoundsInRoot()
    assertThat((bounds.right - bounds.left).value).isWithin(1f).of((root.right - root.left - padding * 2).value)
  }

  @Test
  @Config(qualifiers = "w840dp-h900dp-xxhdpi")
  fun aboutCardsKeepTheirWidthOnATablet() {
    val root = show { AboutContent(onBack = {}, onRow = {}) }
    assertCentredWithin("about-card-0", root, 680.dp)
  }

  @Test
  @Config(qualifiers = "w840dp-h900dp-xxhdpi")
  fun tipsCardsKeepTheirWidthOnATablet() {
    val root = show { TipsContent(onClose = {}) }
    assertCentredWithin("tips-card-0", root, 680.dp)
  }

  @Test
  @Config(qualifiers = "w840dp-h900dp-xxhdpi")
  fun introTextKeepsItsWidthOnATablet() {
    val root = show { IntroContent(onClose = {}, onAction = {}, onSetDefaultBrowser = {}) }
    assertCentredWithin("intro-text", root, 560.dp)
  }

  @Test
  @Config(qualifiers = "w411dp-h891dp-xxhdpi")
  fun onAPhoneTheyFillTheWidthLessThePadding() {
    val root = show { AboutContent(onBack = {}, onRow = {}) }
    assertFillsLessPadding("about-card-0", root, 16.dp)
  }

  @Test
  @Config(qualifiers = "w411dp-h891dp-xxhdpi")
  fun onAPhoneTipsFillTheWidthLessThePadding() {
    val root = show { TipsContent(onClose = {}) }
    assertFillsLessPadding("tips-card-0", root, 16.dp)
  }

  @Test
  @Config(qualifiers = "w411dp-h891dp-xxhdpi")
  fun onAPhoneTheIntroTextFillsTheWidthLessThePadding() {
    val root = show { IntroContent(onClose = {}, onAction = {}, onSetDefaultBrowser = {}) }
    assertFillsLessPadding("intro-text", root, 24.dp)
  }
}
