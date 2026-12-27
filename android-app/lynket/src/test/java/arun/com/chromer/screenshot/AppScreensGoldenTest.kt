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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.browsing.providerselection.ModernProviderSelectionViewModel.ProviderSelectionUiState
import arun.com.chromer.ui.about.AboutContent
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.changelog.ChangelogDialog
import arun.com.chromer.ui.intro.IntroContent
import arun.com.chromer.ui.perapp.PerAppContent
import arun.com.chromer.ui.perapp.PerAppState
import arun.com.chromer.ui.providerselection.ProviderSelectionContent
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import arun.com.chromer.ui.tips.TipsContent
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the app screens in the states that used to break: the changelog in a short window,
 * the intro narrow at double text size, About and Tips on a tablet, and the provider and per-app
 * screens when their list could not be loaded. Record with `./gradlew :lynket:recordRoborazziDebug`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = PHONE)
class AppScreensGoldenTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private fun capture(theme: ThemeMode = ThemeMode.Light, fontScale: Float? = null, content: @Composable () -> Unit) {
    composeRule.setContent {
      val density = LocalDensity.current
      CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale ?: density.fontScale)) {
        ChromerTheme(themeMode = theme) {
          Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) { content() }
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.onRoot().captureRoboImage()
  }

  @Composable
  private fun providersError() = ProviderSelectionContent(
    state = ProviderSelectionUiState.Error("android.os.DeadSystemException"),
    onBack = {},
    onUseProvider = {},
    onInstall = {},
    onUseWebView = {},
    onGetChrome = {},
    onRetry = {},
  )

  @Composable
  private fun perAppError() = perApp(PerAppState(loadFailed = true))

  @Composable
  private fun perApp(state: PerAppState) = PerAppContent(
    state = state,
    enabled = false,
    onBack = {},
    onSearch = {},
    onRefresh = {},
    onMaster = {},
    onBlacklist = { _, _ -> },
    onIncognito = { _, _ -> },
  )

  @Config(qualifiers = SHORT)
  @Test fun changelog_short() = capture {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ChangelogDialog(onOk = {}, onRate = {}) }
  }

  @Config(qualifiers = NARROW)
  @Test fun intro_narrow_font200() = capture(fontScale = 2f) {
    IntroContent(onClose = {}, onAction = {}, onSetDefaultBrowser = {})
  }

  @Config(qualifiers = TABLET)
  @Test fun about_tablet() = capture { AboutContent(onBack = {}, onRow = {}) }

  @Config(qualifiers = TABLET)
  @Test fun tips_tablet() = capture { TipsContent(onClose = {}) }

  @Test fun providers_error_phone() = capture { providersError() }

  @Test fun per_app_error_phone() = capture { perAppError() }

  @Test fun per_app_error_dark_phone() = capture(ThemeMode.Dark) { perAppError() }

  @Test fun per_app_empty_phone() = capture { perApp(PerAppState(apps = emptyList())) }

  @Test fun per_app_empty_dark_font200_phone() = capture(ThemeMode.Dark, fontScale = 2f) { perApp(PerAppState(apps = emptyList())) }
}

private const val PHONE = "w411dp-h891dp-xxhdpi"
private const val SHORT = "w640dp-h320dp-xxhdpi"
private const val NARROW = "w320dp-h640dp-xxhdpi"
private const val TABLET = "w840dp-h900dp-xxhdpi"
