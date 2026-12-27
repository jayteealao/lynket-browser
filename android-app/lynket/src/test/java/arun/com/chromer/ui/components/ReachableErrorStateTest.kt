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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The picture of a full-page error goes when the room left after the bars is short. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp")
class ReachableErrorStateTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private fun show(height: Dp, padding: PaddingValues) {
    composeRule.setContent {
      ChromerTheme {
        Box(Modifier.height(height)) {
          ReachableErrorState(contentPadding = padding) { showBlob ->
            ErrorState(title = "Title", body = "Body", retryLabel = "Retry", onRetry = {}, showBlob = showBlob)
          }
        }
      }
    }
  }

  @Test
  fun aTallAreaWithoutBarsKeepsThePicture() {
    show(400.dp, PaddingValues(0.dp))
    composeRule.onNodeWithTag("error-state-blob", useUnmergedTree = true).assertExists()
  }

  @Test
  fun barsOverThePageCountAgainstTheRoomForThePicture() {
    // 400 dp is tall enough alone, but 48 dp above and 64 dp below leave 288 dp.
    show(400.dp, PaddingValues(top = 48.dp, bottom = 64.dp))
    composeRule.onNodeWithTag("error-state-blob", useUnmergedTree = true).assertDoesNotExist()
    composeRule.onNodeWithTag("error-state", useUnmergedTree = true).assertExists()
  }
}
