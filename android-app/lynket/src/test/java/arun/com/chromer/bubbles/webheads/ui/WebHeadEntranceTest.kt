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
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.bubbles.webheads.motion.TrashTick
import arun.com.chromer.bubbles.webheads.motion.WebHeadHost
import arun.com.chromer.bubbles.webheads.motion.WebHeadMotion
import arun.com.chromer.bubbles.webheads.motion.WebHeadState
import arun.com.chromer.bubbles.webheads.motion.WebHeadsController
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A new web head grows in when it appears; with reduced motion, and for a head drawn straight from
 * its state (a preview or a screenshot), it shows at its size on its first frame.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class WebHeadEntranceTest {

  /** The animator duration scale the head sees; 0 is reduced motion. */
  private val motion = object : MotionDurationScale {
    var factor by mutableFloatStateOf(1f)
    override val scaleFactor: Float get() = factor
  }

  @get:Rule
  val composeRule = createComposeRule(effectContext = motion)

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  /** The controller's motion never runs here (its tuck-in after 6 s has no frame clock): only the head draws. */
  private val controllerScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher())

  /** A host with no windows: the head is drawn by this test. */
  private val host = object : WebHeadHost {
    override fun addHeadWindow(head: WebHeadState, x: Int, y: Int) = Unit
    override fun moveHeadWindow(head: WebHeadState, x: Int, y: Int) = Unit
    override fun setHeadWindowVisible(head: WebHeadState, visible: Boolean) = Unit
    override fun removeHeadWindow(head: WebHeadState) = Unit
    override fun onHeadClick(head: WebHeadState) = Unit
    override fun onHeadsLongPress() = Unit
    override fun onHeadDestroyed(head: WebHeadState, isLastHead: Boolean) = Unit
    override fun onTrashShown(shown: Boolean) = Unit
    override fun onTrashTick(head: WebHeadState, tick: TrashTick) = Unit
  }

  @Before
  fun holdTheClock() {
    composeRule.mainClock.autoAdvance = false
  }

  @After
  fun stopTheController() = controllerScope.cancel()

  /** A head as the service gets it: added by a real controller. */
  private fun addedHead(): WebHeadState = WebHeadsController(
    host = host,
    scope = controllerScope,
    dispWidth = 1080,
    dispHeight = 2400,
    density = 2.625f,
    screenWidthDp = 411,
    headWindowPx = 178,
    trashWindowPx = 241,
    touchSlop = 21f,
    minFlingVelocity = 131f,
    spawnOnRight = true,
    closeOnOpen = { false },
  ).add("https://example.com").apply { badgeOnLeft = true }

  private fun show(head: WebHeadState) {
    composeRule.setContent {
      ChromerTheme(themeMode = ThemeMode.Light) { WebHeadBubble(head, WebHeadMotion.HEAD_DP.dp, gestures = null) }
    }
  }

  private fun frame(): Bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()

  private fun later(ms: Long): Bitmap {
    composeRule.mainClock.advanceTimeBy(ms)
    return frame()
  }

  @Test
  fun a_new_head_grows_in_and_then_rests() {
    show(addedHead())
    val first = frame()

    val settled = later(1_000)
    assertThat(settled.sameAs(first)).isFalse()
    assertThat(later(500).sameAs(settled)).isTrue()
  }

  @Test
  fun with_reduced_motion_a_new_head_shows_at_its_size_on_its_first_frame() {
    motion.factor = 0f
    show(addedHead())
    val first = frame()

    assertThat(later(1_000).sameAs(first)).isTrue()
  }

  @Test
  fun a_head_drawn_from_its_state_shows_at_its_size_on_its_first_frame() {
    val head = WebHeadState("https://example.com").apply {
      isMaster = true
      revealed = true
      badgeOnLeft = true
    }
    show(head)
    val first = frame()

    assertThat(later(1_000).sameAs(first)).isTrue()
  }
}
