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

package arun.com.chromer.ui.settings

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.bubbles.system.BubbleGate
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.data.preferences.TestStore
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.settings.Preferences
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.navigation.LynketKey
import arun.com.chromer.ui.navigation.LynketNavigator
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import arun.com.chromer.util.events.EventBus
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * The Android pages settings open: the default browser card asks for the browser role (the default
 * apps page before Android 10, or when Android ends the request at once because the role was
 * refused for good), and Grant opens the notification settings when notifications were refused for
 * good. A system dialog on a phone is not drawn here; the started intents are what is checked.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SettingsSystemPagesTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val activity: ComponentActivity get() = composeRule.activity
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  @After
  fun tearDown() = scope.cancel()

  private fun string(id: Int) = activity.getString(id)

  private fun showSettings() {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
      shadowOf(activity.getSystemService(RoleManager::class.java)).addAvailableRole(RoleManager.ROLE_BROWSER)
    }
    composeRule.setContent {
      ChromerTheme(themeMode = ThemeMode.Light) { SettingsScreen(LynketNavigator(mutableStateListOf(LynketKey.Settings))) }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("default-browser-card").assertIsDisplayed()
  }

  private fun tapSet() {
    composeRule.onNodeWithText(string(R.string.settings_set)).performClick()
    composeRule.waitForIdle()
  }

  // The default browser card

  @Test
  fun theCardAsksForTheBrowserRole() {
    showSettings()
    tapSet()

    val started = shadowOf(activity).nextStartedActivityForResult
    assertThat(started).isNotNull()
    assertThat(started.intent.action).isEqualTo(ACTION_REQUEST_ROLE)
    assertThat(started.intent.getStringExtra(EXTRA_ROLE_NAME)).isEqualTo(RoleManager.ROLE_BROWSER)
    assertThat(shadowOf(activity).nextStartedActivity).isNull()
  }

  @Test
  fun aRoleRefusedForGoodOpensTheDefaultAppsPage() {
    showSettings()
    tapSet()
    val request = shadowOf(activity).nextStartedActivityForResult

    // Android ends the request at once, with no dialog.
    shadowOf(activity).receiveResult(request.intent, Activity.RESULT_CANCELED, null)
    composeRule.waitForIdle()

    assertThat(shadowOf(activity).nextStartedActivity?.action).isEqualTo(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
  }

  @Test
  fun aRoleDialogThePersonClosesOpensNothingElse() {
    showSettings()
    tapSet()
    val request = shadowOf(activity).nextStartedActivityForResult

    // The dialog showed and the person closed it a moment later.
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    shadowOf(activity).receiveResult(request.intent, Activity.RESULT_CANCELED, null)
    composeRule.waitForIdle()

    assertThat(shadowOf(activity).nextStartedActivity).isNull()
  }

  @Test
  @Config(sdk = [28])
  fun beforeAndroid10TheCardOpensTheDefaultAppsPage() {
    showSettings()
    tapSet()

    val started = shadowOf(activity).nextStartedActivityForResult
    assertThat(started.intent.action).isEqualTo(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
    assertThat(started.intent.action).isNotEqualTo(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
  }

  @Test
  @Config(qualifiers = "w411dp-h400dp")
  fun aReturnFromASubScreenKeepsThePlaceWithTheCardShown() {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
      shadowOf(activity.getSystemService(RoleManager::class.java)).addAvailableRole(RoleManager.ROLE_BROWSER)
    }
    var onScreen by mutableStateOf(true)
    composeRule.setContent {
      val holder = rememberSaveableStateHolder()
      ChromerTheme(themeMode = ThemeMode.Light) {
        if (onScreen) {
          holder.SaveableStateProvider("settings") { SettingsScreen(LynketNavigator(mutableStateListOf(LynketKey.Settings))) }
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("default-browser-card").assertIsDisplayed()
    composeRule.onNodeWithTag("settings-list").performScrollToNode(hasTestTag("row-about"))
    composeRule.waitForIdle()
    assertThat(composeRule.onAllNodesWithTag("default-browser-card").fetchSemanticsNodes().isEmpty() ||
      runCatching { composeRule.onNodeWithTag("default-browser-card").assertIsDisplayed() }.isFailure).isTrue()

    // A sub-screen covers settings, then Back shows it again: the card is still needed, the place stays.
    onScreen = false
    composeRule.waitForIdle()
    onScreen = true
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("row-about").assertIsDisplayed()
    assertThat(runCatching { composeRule.onNodeWithTag("default-browser-card").assertIsDisplayed() }.isFailure).isTrue()
  }

  // Grant on the notification explainer

  private fun showNotificationExplainer() {
    val repository = UserPreferencesRepository(TestStore().dataStore, scope)
    val viewModel = SettingsViewModel(
      activity.application,
      repository,
      Preferences(activity.application, repository, scope),
      mockk<TabsManager>(relaxed = true),
      EventBus(),
      BubbleGate(activity.application),
    )
    viewModel.chooseMode(BrowsingMode.WebHeads, overlayGranted = true, notificationsAllowed = false)
    composeRule.setContent {
      val dialogs by viewModel.dialogs.collectAsStateWithLifecycle()
      ChromerTheme(themeMode = ThemeMode.Light) { SettingsDialogHost(dialogs.firstOrNull(), viewModel) }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithText(string(R.string.grant)).performClick()
    composeRule.waitForIdle()
  }

  /** Android answers the permission request with a refusal, after [after] when a prompt showed. */
  private fun refuse(after: Duration = Duration.ZERO) {
    val request = shadowOf(activity).lastRequestedPermission
    assertThat(request.requestedPermissions).asList().contains(Manifest.permission.POST_NOTIFICATIONS)
    if (!after.isZero) shadowOf(Looper.getMainLooper()).idleFor(after)
    @Suppress("DEPRECATION") // sdlc-debt: the test answers the request the way the platform does; no newer test hook exists.
    activity.onRequestPermissionsResult(
      request.requestCode,
      arrayOf(Manifest.permission.POST_NOTIFICATIONS),
      intArrayOf(PackageManager.PERMISSION_DENIED),
    )
    composeRule.waitForIdle()
  }

  private companion object {
    // RoleManager.ACTION_REQUEST_ROLE and Intent.EXTRA_ROLE_NAME are system API, so the SDK stubs hide them.
    const val ACTION_REQUEST_ROLE = "android.app.role.action.REQUEST_ROLE"
    const val EXTRA_ROLE_NAME = "android.intent.extra.ROLE_NAME"
  }

  @Test
  fun grantAfterARefusalForGoodOpensTheNotificationSettings() {
    showNotificationExplainer()
    refuse()

    val started = shadowOf(activity).nextStartedActivity
    assertThat(started).isNotNull()
    assertThat(started.action).isAnyOf(Settings.ACTION_APP_NOTIFICATION_SETTINGS, Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    if (started.action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
      assertThat(started.getStringExtra(Settings.EXTRA_APP_PACKAGE)).isEqualTo(activity.packageName)
    }
  }

  @Test
  fun aRefusalAndroidWouldExplainOpensNothing() {
    shadowOf(activity.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS, true)
    showNotificationExplainer()
    refuse()

    assertThat(shadowOf(activity).nextStartedActivity).isNull()
  }

  @Test
  fun aFirstPromptClosedWithoutAnAnswerOpensNothing() {
    showNotificationExplainer()
    // The prompt showed, and the person closed it with Back a moment later.
    refuse(after = Duration.ofSeconds(2))

    assertThat(shadowOf(activity).nextStartedActivity).isNull()
  }
}
