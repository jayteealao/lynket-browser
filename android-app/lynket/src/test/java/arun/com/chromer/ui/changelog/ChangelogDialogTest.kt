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

package arun.com.chromer.ui.changelog

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Rate and OK stay on screen and full size however short the window; the notes scroll instead. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ChangelogDialogTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private fun showDialog() {
    composeRule.setContent {
      ChromerTheme {
        Box(Modifier.fillMaxSize().testTag("root"), contentAlignment = Alignment.Center) {
          ChangelogDialog(onOk = {}, onRate = {})
        }
      }
    }
    composeRule.waitForIdle()
  }

  private fun assertButtonsReachable() {
    val root = composeRule.onNodeWithTag("root").getBoundsInRoot()
    for (tag in listOf("changelog-ok", "changelog-rate")) {
      val button = composeRule.onNodeWithTag(tag)
      button.assertIsDisplayed()
      val bounds = button.getBoundsInRoot()
      assertThat(bounds.bottom - bounds.top).isAtLeast(48.dp)
      assertThat(bounds.bottom).isAtMost(root.bottom)
      assertThat(bounds.top).isAtLeast(root.top)
    }
  }

  @Test
  @Config(qualifiers = "w640dp-h320dp-xxhdpi")
  fun shortWindowKeepsRateAndOkOnScreen() {
    showDialog()
    assertButtonsReachable()
  }

  @Test
  @Config(qualifiers = "w411dp-h891dp-xxhdpi")
  fun phoneKeepsTheButtonsAndTheNotesStillScroll() {
    showDialog()
    assertButtonsReachable()
    val body = composeRule.onNodeWithTag("changelog-body")
    val range = { body.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange] }
    assertThat(range().maxValue()).isGreaterThan(0f)
    assertThat(range().value()).isEqualTo(0f)
    body.performTouchInput { swipeUp() }
    composeRule.waitForIdle()
    // The notes scroll inside their own box, and the buttons stay.
    assertThat(range().value()).isGreaterThan(0f)
    assertButtonsReachable()
  }
}
