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

package arun.com.chromer.browsing.newtab

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * New tab keeps out of the back stack by finishing when it stops, except while the speech
 * recogniser it started covers it: then it stays, takes the recognised text and opens it.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class NewTabDialogActivityVoiceTest {
  @get:Rule(order = 0)
  val hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1)
  val composeRule = createEmptyComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val application: Application get() = RuntimeEnvironment.getApplication()

  @Before
  fun setup() {
    hiltRule.inject()
  }

  private fun open() = Robolectric.buildActivity(NewTabDialogActivity::class.java, Intent(application, NewTabDialogActivity::class.java)).setup()

  @Test
  fun aRecogniserThatCoversNewTabGetsItsResultThere() {
    val controller = open()
    composeRule.onNodeWithContentDescription("Voice search").performClick()
    composeRule.waitForIdle()
    val request = shadowOf(controller.get()).nextStartedActivityForResult
    assertThat(request.intent.action).isEqualTo(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)

    // The recogniser covers the screen: New tab stops, and must not finish.
    controller.pause().stop()
    assertThat(controller.get().isFinishing).isFalse()

    shadowOf(controller.get()).receiveResult(
      request.intent,
      Activity.RESULT_OK,
      Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("example.org")),
    )
    controller.restart().start().resume()
    ShadowLooper.idleMainLooper()
    composeRule.waitForIdle()

    // The text was opened, which ends New tab.
    assertThat(controller.get().isFinishing).isTrue()
  }

  /** With no recogniser on the phone, nothing will answer: New tab does not wait and finishes when left. */
  @Test
  fun withNoRecogniserNewTabStillFinishesWhenItStops() {
    shadowOf(application).checkActivities(true)
    val controller = open()
    composeRule.onNodeWithContentDescription("Voice search").performClick()
    composeRule.waitForIdle()
    controller.pause().stop()
    assertThat(controller.get().isFinishing).isTrue()
  }

  @Test
  fun withoutAVoiceRequestNewTabFinishesWhenItStops() {
    val controller = open()
    controller.pause().stop()
    assertThat(controller.get().isFinishing).isTrue()
  }

  @Test
  fun aRotationDoesNotFinishNewTab() {
    val controller = open()
    controller.configurationChange()
    assertThat(controller.get().isFinishing).isFalse()
  }
}
