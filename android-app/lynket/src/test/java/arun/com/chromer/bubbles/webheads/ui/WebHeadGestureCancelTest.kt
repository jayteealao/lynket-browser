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

package arun.com.chromer.bubbles.webheads.ui

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.bubbles.webheads.motion.WebHeadMotion
import arun.com.chromer.bubbles.webheads.motion.WebHeadState
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A touch on a head that the system takes over (a cancel) is not a lift: it opens nothing, flings
 * nothing and closes nothing. A real lift still taps.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class WebHeadGestureCancelTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val log = mutableListOf<String>()

  private val gestures = object : WebHeadGestures {
    override fun onDown(head: WebHeadState, raw: Offset) { log += "down" }
    override fun onMove(head: WebHeadState, raw: Offset) = Unit
    override fun onUp(head: WebHeadState, velocity: Offset, raw: Offset, tap: Boolean) { log += "up tap=$tap" }
    override fun onLongPress(head: WebHeadState) { log += "long" }
    override fun onCancel(head: WebHeadState) { log += "cancel" }
  }

  private fun show() {
    val head = WebHeadState("https://example.com/").apply {
      website = Website("https://example.com/").apply { title = "Example Domain" }
      isMaster = true
      revealed = true
      badgeCount = 1
      stackPosition = 1
    }
    composeRule.setContent { ChromerTheme { WebHeadBubble(head, WebHeadMotion.HEAD_DP.dp, gestures) } }
    composeRule.waitForIdle()
  }

  private val theHead get() = composeRule.onNodeWithTag(WEB_HEAD_TEST_TAG)

  @Test
  fun aCancelledTouchIsNotATap() {
    show()
    theHead.performTouchInput {
      down(center)
      cancel()
    }
    composeRule.waitForIdle()
    assertThat(log).containsExactly("down", "cancel").inOrder()
  }

  @Test
  fun aCancelledDragIsNotAFling() {
    show()
    theHead.performTouchInput {
      down(center)
      moveBy(Offset(60f, 0f))
      moveBy(Offset(60f, 0f))
      cancel()
    }
    composeRule.waitForIdle()
    assertThat(log).containsExactly("down", "cancel").inOrder()
  }

  @Test
  fun aLiftIsStillATap() {
    show()
    theHead.performTouchInput {
      down(center)
      up()
    }
    composeRule.waitForIdle()
    assertThat(log).containsExactly("down", "up tap=true").inOrder()
  }
}
