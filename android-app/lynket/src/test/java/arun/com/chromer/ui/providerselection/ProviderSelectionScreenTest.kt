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
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.browsing.providerselection.ModernProviderSelectionViewModel.ProviderSelectionUiState
import arun.com.chromer.data.apps.model.Provider
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.navigation.LynketEntries
import arun.com.chromer.ui.navigation.LynketKey
import arun.com.chromer.ui.navigation.LynketNavDisplay
import arun.com.chromer.ui.navigation.LynketNavigator
import arun.com.chromer.ui.settings.components.SettingsScaffold
import arun.com.chromer.ui.theme.ChromerTheme
import com.google.common.truth.Truth.assertThat
import arun.com.chromer.browsing.providerselection.ModernProviderSelectionViewModel
import arun.com.chromer.data.apps.AppRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import org.robolectric.shadows.ShadowToast
import java.io.IOException
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The provider screen: its failed-load state, its guarded taps and its refresh on return. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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

  // Back and Use close only this screen, once.

  private val firefox = Provider("org.mozilla.firefox", "Firefox", icon, installed = false)
  private val success = ProviderSelectionUiState.Success(listOf(chrome, firefox), selectedPackage = null, usingWebView = false)

  private class Calls {
    val selected = mutableListOf<String>()
    var webView = 0
    var refreshes = 0
  }

  private fun showInDisplay(calls: Calls, middleWithBack: Boolean = false): LynketNavigator {
    val navigator = LynketNavigator(mutableStateListOf(LynketKey.Home, LynketKey.History, LynketKey.ProviderSelection))
    val entries = LynketEntries(
      home = { Text("fake home") },
      history = { nav ->
        if (middleWithBack) {
          // A screen with its own back arrow at the same place, guarded as the settings screens guard it.
          SettingsScaffold(title = "Middle", onBack = dropUnlessResumed { nav.back() }) { item { Text("middle") } }
        } else {
          Text("fake history")
        }
      },
      tabs = {},
      intro = {},
      changelog = {},
      providerSelection = { nav ->
        ProviderSelectionRoute(
          navigator = nav,
          state = success,
          selectProvider = { calls.selected += it.packageName },
          selectWebView = { calls.webView++ },
          refresh = { calls.refreshes++ },
          openPlayStore = {},
        )
      },
    )
    composeRule.setContent { ChromerTheme { LynketNavDisplay(navigator = navigator, entries = entries) } }
    composeRule.waitForIdle()
    return navigator
  }

  private fun frames(count: Int) = repeat(count) {
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.waitForIdle()
  }

  private fun settle() {
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
  }

  private fun backArrow() = composeRule.onNodeWithContentDescription(string(R.string.back))

  @Test
  fun twoQuickBacksCloseOnlyTheProviderScreen() {
    val navigator = showInDisplay(Calls())
    composeRule.mainClock.autoAdvance = false

    backArrow().performClick()
    frames(2)
    backArrow().performClick()
    settle()

    assertThat(navigator.backStack).containsExactly(LynketKey.Home, LynketKey.History).inOrder()
  }

  @Test
  fun useWebViewThenBackClosesOnlyTheProviderScreen() {
    val calls = Calls()
    val navigator = showInDisplay(calls)
    composeRule.onNodeWithTag("provider-webview").performClick()
    composeRule.waitForIdle()
    composeRule.mainClock.autoAdvance = false

    composeRule.onNodeWithText(string(android.R.string.yes)).performClick()
    frames(2)
    backArrow().performClick()
    settle()

    assertThat(navigator.backStack).containsExactly(LynketKey.Home, LynketKey.History).inOrder()
    assertThat(calls.webView).isEqualTo(1)
  }

  @Test
  fun useProviderThenBackClosesOnlyTheProviderScreen() {
    val calls = Calls()
    val navigator = showInDisplay(calls)
    composeRule.onNodeWithTag("provider-com.android.chrome").performClick()
    composeRule.waitForIdle()
    composeRule.mainClock.autoAdvance = false

    composeRule.onNodeWithTag("provider-confirm").performClick()
    frames(2)
    backArrow().performClick()
    settle()

    assertThat(navigator.backStack).containsExactly(LynketKey.Home, LynketKey.History).inOrder()
    assertThat(calls.selected).containsExactly("com.android.chrome")
  }

  @Test
  fun aSettledProviderScreenStillTakesBack() {
    val navigator = showInDisplay(Calls())

    backArrow().performClick()
    settle()

    assertThat(navigator.backStack).containsExactly(LynketKey.Home, LynketKey.History).inOrder()
  }

  // A choice closes the screen before it is stored.

  @Test
  fun aChoiceThatCannotBeStoredIsToldAfterTheScreenClosed() {
    val apps = mockk<AppRepository> { coEvery { allProviders() } returns listOf(chrome) }
    val preferences = mockk<UserPreferencesRepository> {
      every { userPreferencesFlow } returns flowOf(UserPreferencesRepository.UserPreferences())
      coEvery { setCustomTabPackage(any()) } throws IOException("disk full")
    }
    val viewModel = ModernProviderSelectionViewModel(apps, preferences, mockk(relaxed = true))
    val navigator = LynketNavigator(mutableStateListOf(LynketKey.Home, LynketKey.ProviderSelection))
    composeRule.setContent { ChromerTheme { ProviderSelectionScreen(navigator, viewModel) } }
    composeRule.waitUntil(5_000) { viewModel.uiState.value is ProviderSelectionUiState.Success }

    composeRule.onNodeWithTag("provider-com.android.chrome").performClick()
    composeRule.onNodeWithTag("provider-confirm").performClick()
    composeRule.waitForIdle()

    assertThat(navigator.backStack).containsExactly(LynketKey.Home)
    assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo(string(R.string.setting_not_saved))
  }

  // A return to the screen reads the providers again.

  private class TestOwner : LifecycleOwner {
    val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
  }

  @Test
  fun theFirstResumeDoesNotRefreshAndEachReturnDoes() {
    val owner = TestOwner()
    composeRule.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
    val calls = Calls()
    val navigator = LynketNavigator(mutableStateListOf(LynketKey.Home, LynketKey.ProviderSelection))
    composeRule.setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides owner) {
        ChromerTheme {
          ProviderSelectionRoute(
            navigator = navigator,
            state = success,
            selectProvider = {},
            selectWebView = {},
            refresh = { calls.refreshes++ },
            openPlayStore = {},
          )
        }
      }
    }
    composeRule.waitForIdle()
    assertThat(calls.refreshes).isEqualTo(0)

    composeRule.runOnUiThread {
      owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
      owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }
    composeRule.waitForIdle()
    assertThat(calls.refreshes).isEqualTo(1)
  }

  @Test
  fun detailsLeftOpenOnInstallTurnToUseWhenTheBrowserArrives() {
    var state by mutableStateOf<ProviderSelectionUiState>(success)
    val used = mutableListOf<String>()
    composeRule.setContent {
      ChromerTheme {
        ProviderSelectionContent(
          state = state,
          onBack = {},
          onUseProvider = { used += it.packageName },
          onInstall = {},
          onUseWebView = {},
          onGetChrome = {},
          onRetry = {},
        )
      }
    }
    composeRule.onNodeWithTag("provider-org.mozilla.firefox").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("provider-confirm").assertTextEquals(string(R.string.install))

    // The quiet refresh on return replaces the list with no loading state in between.
    state = success.copy(providers = listOf(chrome, firefox.copy(installed = true)))
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("provider-confirm").assertTextEquals(string(R.string.use)).performClick()
    assertThat(used).containsExactly("org.mozilla.firefox")
  }

  @Test
  fun aReturnAfterTheActivityWasMadeAgainStillRefreshes() {
    val owner = TestOwner()
    composeRule.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
    val calls = Calls()
    val navigator = LynketNavigator(mutableStateListOf(LynketKey.Home, LynketKey.ProviderSelection))
    val restoration = StateRestorationTester(composeRule)
    restoration.setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides owner) {
        ChromerTheme {
          ProviderSelectionRoute(
            navigator = navigator,
            state = success,
            selectProvider = {},
            selectWebView = {},
            refresh = { calls.refreshes++ },
            openPlayStore = {},
          )
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.runOnUiThread { owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE) }

    // The person is in the store; the phone turns and the screen is made again from saved state.
    restoration.emulateSavedInstanceStateRestore()
    composeRule.runOnUiThread { owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME) }
    composeRule.waitForIdle()

    assertThat(calls.refreshes).isEqualTo(1)
  }

  // The screen under the provider screen has a back arrow where the second tap lands.

  private fun tapBackSpotTwice(framesBetween: Int): LynketNavigator {
    val navigator = showInDisplay(Calls(), middleWithBack = true)
    val arrow = backArrow().getBoundsInRoot()
    val spot = Offset(((arrow.left + arrow.right) / 2).value, ((arrow.top + arrow.bottom) / 2).value) * composeRule.density.density
    composeRule.mainClock.autoAdvance = false
    composeRule.onRoot().performTouchInput { click(spot) }
    frames(framesBetween)
    composeRule.onRoot().performTouchInput { click(spot) }
    settle()
    return navigator
  }

  @Test
  fun aSecondTapEarlyInTheTransitionDoesNotCloseTheScreenUnder() {
    val navigator = tapBackSpotTwice(framesBetween = 2)
    assertThat(navigator.backStack).containsExactly(LynketKey.Home, LynketKey.History).inOrder()
  }

  @Test
  fun aSecondTapLateInTheTransitionDoesNotCloseTheScreenUnder() {
    // The fade-through takes 200 ms; 11 frames of 16 ms land the second tap just before it ends.
    val navigator = tapBackSpotTwice(framesBetween = 11)
    assertThat(navigator.backStack).containsExactly(LynketKey.Home, LynketKey.History).inOrder()
  }
}
