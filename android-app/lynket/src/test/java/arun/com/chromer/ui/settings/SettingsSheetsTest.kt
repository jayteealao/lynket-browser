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

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.settings.SettingsKeyTable.ANIMATION_TYPE
import arun.com.chromer.ui.settings.SettingsKeyTable.MINIMIZE_BEHAVIOR
import arun.com.chromer.ui.settings.SettingsKeyTable.TOOLBAR_COLOR
import arun.com.chromer.ui.settings.SettingsKeyTable.TOOLBAR_COLOR_PREF
import arun.com.chromer.ui.settings.components.APP_PICKER_SETTLED
import arun.com.chromer.ui.settings.components.AppPickerSheet
import arun.com.chromer.ui.settings.components.PrimaryPalette
import arun.com.chromer.ui.settings.components.hexOf
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The list, colour and app sheets of settings. A pick is reported once at once, and the sheet then
 * slides away with its own motion before its caller closes it; a second tap during the motion does
 * nothing. In a short window or at 200 % text every choice, the hex field and Done can be reached.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SettingsSheetsTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val context: Application get() = ApplicationProvider.getApplicationContext()
  private val defaults: SettingsValues get() = SettingsValues.from(emptyPreferences(), context)
  private val writes = mutableListOf<Pair<String, Any?>>()

  private fun show(content: @Composable () -> Unit) {
    composeRule.setContent { ChromerTheme(themeMode = ThemeMode.Light) { content() } }
    composeRule.waitForIdle()
  }

  private fun labels(array: Int): List<String> = context.resources.getStringArray(array).toList()

  private fun topOf(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().top

  /**
   * With the clock held: [pick] reports once, the sheet [tag] still shows two frames later lower
   * than before, [again] reports nothing more, and a second later the sheet is gone.
   */
  private fun assertPickThenSlideAway(tag: String, picks: () -> Int, pick: () -> Unit, again: () -> Unit) {
    composeRule.waitForIdle()
    composeRule.mainClock.autoAdvance = false
    val before = topOf(tag)

    pick()
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.mainClock.advanceTimeByFrame()

    assertThat(picks()).isEqualTo(1)
    composeRule.onNodeWithTag(tag, useUnmergedTree = true).assertExists()
    assertThat(topOf(tag)).isGreaterThan(before)

    again()
    composeRule.mainClock.advanceTimeByFrame()
    assertWithMessage("picks after a second tap during the motion").that(picks()).isEqualTo(1)

    composeRule.mainClock.advanceTimeBy(1_000)
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    assertThat(composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()).isEmpty()
  }

  /** A choice of the open list sheet; the row under it shows the stored label too. */
  private fun choice(label: String) = composeRule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("list-dialog")))

  @Test
  fun theListSheetReportsAPickThenSlidesAway() {
    show {
      LookAndFeelContent(defaults, showWallpaperColours = false, onBack = {}, onSet = { k, v -> writes += k to v }, openList = ANIMATION_TYPE)
    }
    val choices = labels(R.array.animationValues)
    assertPickThenSlideAway(
      tag = "list-dialog",
      picks = { writes.count { it.first == ANIMATION_TYPE } },
      pick = { choice(choices[1]).performClick() },
      again = { choice(choices[2]).performClick() },
    )
    assertThat(writes).containsExactly(ANIMATION_TYPE to labels(R.array.animationKeys)[1].toInt())
  }

  @Test
  fun theColourSheetReportsDoneThenSlidesAway() {
    show {
      LookAndFeelContent(
        defaults.with(TOOLBAR_COLOR_PREF to true),
        showWallpaperColours = false,
        onBack = {},
        onSet = { k, v -> writes += k to v },
        openColour = TOOLBAR_COLOR,
      )
    }
    assertPickThenSlideAway(
      tag = "colour-hex",
      picks = { writes.count { it.first == TOOLBAR_COLOR } },
      pick = { composeRule.onNodeWithTag("colour-done").performSemanticsAction(SemanticsActions.OnClick) },
      again = { composeRule.onNodeWithTag("colour-done").performSemanticsAction(SemanticsActions.OnClick) },
    )
  }

  @Test
  fun theAppPickerReportsAPickThenSlidesAway() {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org/"))
    listOf("org.example.one" to "Browser One", "org.example.two" to "Browser Two").forEach { (pkg, label) ->
      shadowOf(context.packageManager).addResolveInfoForIntent(
        intent,
        ResolveInfo().apply {
          nonLocalizedLabel = label
          activityInfo = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.Main"
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
          }
        },
      )
    }
    val picked = mutableListOf<String>()
    var open by mutableStateOf(true)
    show {
      if (open) {
        AppPickerSheet(title = "Open with…", intent = intent, onPick = { picked += it.label }, onDismiss = { open = false })
      }
    }
    composeRule.waitUntil(10_000) {
      composeRule.onAllNodesWithTag(APP_PICKER_SETTLED, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }
    assertPickThenSlideAway(
      // The grid inside the sheet: it moves with the sheet as it slides away.
      tag = APP_PICKER_SETTLED,
      picks = { picked.size },
      pick = { composeRule.onNodeWithText("Browser One").performClick() },
      again = { composeRule.onNodeWithText("Browser Two").performClick() },
    )
    assertThat(picked).containsExactly("Browser One")
    assertThat(open).isFalse()
  }

  /** Every choice of the Minimize list is reached by scrolling and a tap writes it. */
  private fun assertEveryMinimizeChoiceCanBeReached() {
    RuntimeEnvironment.setFontScale(2f)
    show {
      BrowsingOptionsContent(defaults, null, onBack = {}, onSet = { k, v -> writes += k to v }, onOpen = {}, onPickApp = {}, openList = true)
    }
    val choices = labels(R.array.minimizePreferenceValues)
    choices.forEach { composeRule.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
    composeRule.onNodeWithText(choices.last()).performScrollTo().performClick()
    composeRule.waitForIdle()
    assertThat(writes).containsExactly(MINIMIZE_BEHAVIOR to labels(R.array.minimizePreferenceKeys).last())
  }

  /** Every swatch, the hex field and Done are reached by scrolling, and Done writes the colour. */
  private fun assertTheWholeColourSheetCanBeReached() {
    RuntimeEnvironment.setFontScale(2f)
    show {
      LookAndFeelContent(defaults, showWallpaperColours = false, onBack = {}, onSet = { k, v -> writes += k to v }, openColour = TOOLBAR_COLOR)
    }
    PrimaryPalette.forEach { colour ->
      composeRule.onNodeWithContentDescription(hexOf(colour), substring = true).performScrollTo().assertIsDisplayed()
    }
    composeRule.onNodeWithTag("colour-hex").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("colour-done").performScrollTo().assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    assertThat(writes.map { it.first }).containsExactly(TOOLBAR_COLOR)
  }

  @Test
  @Config(qualifiers = "w360dp-h320dp")
  fun aShortWindowAtLargeTextReachesEveryListChoice() = assertEveryMinimizeChoiceCanBeReached()

  @Test
  @Config(qualifiers = "w640dp-h360dp-land")
  fun aLandscapeWindowAtLargeTextReachesEveryListChoice() = assertEveryMinimizeChoiceCanBeReached()

  @Test
  @Config(qualifiers = "w360dp-h320dp")
  fun aShortWindowAtLargeTextReachesTheWholeColourSheet() = assertTheWholeColourSheetCanBeReached()

  @Test
  @Config(qualifiers = "w640dp-h360dp-land")
  fun aLandscapeWindowAtLargeTextReachesTheWholeColourSheet() = assertTheWholeColourSheetCanBeReached()
}
