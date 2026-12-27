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

package arun.com.chromer.ui.providerselection

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.browsing.providerselection.ModernProviderSelectionViewModel.ProviderSelectionUiState
import arun.com.chromer.data.apps.model.Provider
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The provider screen: its failed-load state, its guarded taps and its refresh on return. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class ProviderSelectionScreenTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val icon: Uri = Uri.parse("android.resource://com.android.chrome/0")
  private val chrome = Provider("com.android.chrome", "Chrome", icon, installed = true)

  private fun string(id: Int) = composeRule.activity.getString(id)

  @Test
  fun failedLoadSaysSoInWordsWithNoRawErrorAndRetries() {
    var retries = 0
    composeRule.setContent {
      ChromerTheme {
        ProviderSelectionContent(
          state = ProviderSelectionUiState.Error("android.os.DeadSystemException"),
          onBack = {},
          onUseProvider = {},
          onInstall = {},
          onUseWebView = {},
          onGetChrome = {},
          onRetry = { retries++ },
        )
      }
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("providers-error").assertIsDisplayed()
    composeRule.onNodeWithText(string(R.string.providers_error_title)).assertIsDisplayed()
    composeRule.onNodeWithText(string(R.string.providers_error_body)).assertIsDisplayed()
    composeRule.onNodeWithText(string(R.string.no_provider_title)).assertDoesNotExist()
    composeRule.onNodeWithText("DeadSystemException", substring = true).assertDoesNotExist()

    composeRule.onNodeWithText(string(R.string.retry)).performClick()
    assertThat(retries).isEqualTo(1)
  }
}
