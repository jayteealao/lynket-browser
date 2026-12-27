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

import arun.com.chromer.R
import arun.com.chromer.bubbles.system.BubbleSetting
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.ui.settings.SettingsKeyTable.AGGRESSIVE_LOADING
import arun.com.chromer.ui.settings.SettingsKeyTable.AMP_MODE
import arun.com.chromer.ui.settings.SettingsKeyTable.ANIMATION_SPEED
import arun.com.chromer.ui.settings.SettingsKeyTable.ANIMATION_TYPE
import arun.com.chromer.ui.settings.SettingsKeyTable.ARTICLE_MODE
import arun.com.chromer.ui.settings.SettingsKeyTable.ARTICLE_THEME
import arun.com.chromer.ui.settings.SettingsKeyTable.CUSTOM_TAB_SHEET
import arun.com.chromer.ui.settings.SettingsKeyTable.CUSTOM_TAB_SIDE_SHEET
import arun.com.chromer.ui.settings.SettingsKeyTable.DYNAMIC_COLOR
import arun.com.chromer.ui.settings.SettingsKeyTable.DYNAMIC_COLOR_APP
import arun.com.chromer.ui.settings.SettingsKeyTable.DYNAMIC_COLOR_WEB
import arun.com.chromer.ui.settings.SettingsKeyTable.MERGE_TABS
import arun.com.chromer.ui.settings.SettingsKeyTable.MINIMIZE_BEHAVIOR
import arun.com.chromer.ui.settings.SettingsKeyTable.NATIVE_BUBBLES
import arun.com.chromer.ui.settings.SettingsKeyTable.PREFERRED_ACTION
import arun.com.chromer.ui.settings.SettingsKeyTable.TOOLBAR_COLOR
import arun.com.chromer.ui.settings.SettingsKeyTable.TOOLBAR_COLOR_PREF
import arun.com.chromer.ui.settings.SettingsKeyTable.WEB_HEADS_COLOR
import arun.com.chromer.ui.settings.SettingsKeyTable.WEB_HEAD_CLOSE_ON_OPEN
import arun.com.chromer.ui.settings.SettingsKeyTable.WEB_HEAD_ENABLED
import arun.com.chromer.ui.settings.SettingsKeyTable.WEB_HEAD_SIZE
import arun.com.chromer.ui.settings.SettingsKeyTable.WEB_HEAD_SPAWN
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/** The dependent rows and the dialogs of the old preference screens, one rule at a time. */
class SettingsRulesTest {

  private val none = SettingsValues(emptyMap())

  private fun values(vararg pairs: Pair<String, Any?>) = SettingsValues(pairs.toMap())

  @Test
  fun colouredToolbarOffClearsDynamicColourAndItsBoxes() {
    val result = SettingsRules.change(TOOLBAR_COLOR_PREF, false, values(DYNAMIC_COLOR to true), canReadUsageStats = true)
    assertThat(result.writes).containsExactly(
      TOOLBAR_COLOR_PREF, false, DYNAMIC_COLOR, false, DYNAMIC_COLOR_APP, false, DYNAMIC_COLOR_WEB, false,
    )
    assertThat(result.dialogs).isEmpty()
  }

  @Test
  fun colouredToolbarOnWritesOnlyItself() {
    assertThat(SettingsRules.change(TOOLBAR_COLOR_PREF, true, none, true).writes).containsExactly(TOOLBAR_COLOR_PREF, true)
  }

  @Test
  fun colouredToolbarEnablesTheColourAndDynamicColourRows() {
    // The toolbar colour colours the whole app, so it can be changed with the switch off too.
    assertThat(SettingsRules.isEnabled(TOOLBAR_COLOR, values(TOOLBAR_COLOR_PREF to false))).isTrue()
    assertThat(SettingsRules.isEnabled(DYNAMIC_COLOR, values(TOOLBAR_COLOR_PREF to false))).isFalse()
    assertThat(SettingsRules.isEnabled(TOOLBAR_COLOR, values(TOOLBAR_COLOR_PREF to true))).isTrue()
    assertThat(SettingsRules.isEnabled(DYNAMIC_COLOR, values(TOOLBAR_COLOR_PREF to true))).isTrue()
  }

  @Test
  fun dynamicColourOnShowsItsHelp() {
    val result = SettingsRules.change(DYNAMIC_COLOR, true, none, true)
    assertThat(result.dialogs).containsExactly(SettingsDialog.DynamicColourHelp)
  }

  @Test
  fun dynamicColourOffHidesAndClearsItsBoxes() {
    val result = SettingsRules.change(DYNAMIC_COLOR, false, values(DYNAMIC_COLOR_APP to true, DYNAMIC_COLOR_WEB to true), true)
    assertThat(result.writes).containsExactly(DYNAMIC_COLOR, false, DYNAMIC_COLOR_APP, false, DYNAMIC_COLOR_WEB, false)
    assertThat(SettingsRules.isVisible(DYNAMIC_COLOR_APP, values(DYNAMIC_COLOR to false))).isFalse()
    assertThat(SettingsRules.isVisible(DYNAMIC_COLOR_WEB, values(DYNAMIC_COLOR to true))).isTrue()
  }

  @Test
  fun appColourNeedsUsageAccessOnlyWhenChecked() {
    assertThat(SettingsRules.change(DYNAMIC_COLOR_APP, true, none, canReadUsageStats = false).dialogs)
      .containsExactly(SettingsDialog.UsageAccessForAppColour)
    assertThat(SettingsRules.change(DYNAMIC_COLOR_APP, true, none, canReadUsageStats = true).dialogs).isEmpty()
    assertThat(SettingsRules.change(DYNAMIC_COLOR_APP, false, none, canReadUsageStats = false).dialogs).isEmpty()
  }

  @Test
  fun dynamicColourSummaryFollowsTheBoxes() {
    assertThat(SettingsRules.dynamicColourSummary(none)).isEqualTo(R.string.no_option_selected)
    assertThat(SettingsRules.dynamicColourSummary(values(DYNAMIC_COLOR_APP to true))).isEqualTo(R.string.dynamic_summary_app)
    assertThat(SettingsRules.dynamicColourSummary(values(DYNAMIC_COLOR_WEB to true))).isEqualTo(R.string.dynamic_summary_web)
    assertThat(SettingsRules.dynamicColourSummary(values(DYNAMIC_COLOR_APP to true, DYNAMIC_COLOR_WEB to true)))
      .isEqualTo(R.string.dynamic_summary_appweb)
  }

  @Test
  fun noAnimationDisablesItsSpeed() {
    assertThat(SettingsRules.isEnabled(ANIMATION_SPEED, values(ANIMATION_TYPE to 0))).isFalse()
    assertThat(SettingsRules.isEnabled(ANIMATION_SPEED, values(ANIMATION_TYPE to 1))).isTrue()
  }

  @Test
  fun webHeadRowsMinimizeAndTheNoteFollowTheBrowsingMode() {
    // Each stored set, named for the mode it reads as; with both switches on, web heads win.
    val stored = listOf(
      "slide over" to values(WEB_HEAD_ENABLED to false, NATIVE_BUBBLES to false),
      "web heads" to values(WEB_HEAD_ENABLED to true, NATIVE_BUBBLES to false),
      "native bubbles" to values(WEB_HEAD_ENABLED to false, NATIVE_BUBBLES to true),
      "both on, read as web heads" to values(WEB_HEAD_ENABLED to true, NATIVE_BUBBLES to true),
    )
    val expectedMode = listOf(BrowsingMode.SlideOver, BrowsingMode.WebHeads, BrowsingMode.NativeBubbles, BrowsingMode.WebHeads)
    val webHeadRows = listOf(WEB_HEADS_COLOR, WEB_HEAD_SPAWN, WEB_HEAD_SIZE, AGGRESSIVE_LOADING, WEB_HEAD_CLOSE_ON_OPEN)

    stored.zip(expectedMode).forEach { (named, mode) ->
      val (name, set) = named
      assertWithMessage("mode of $name").that(SettingsRules.selectedMode(set)).isEqualTo(mode)
      webHeadRows.forEach { key ->
        assertWithMessage("$key enabled in $name").that(SettingsRules.isEnabled(key, set))
          .isEqualTo(mode == BrowsingMode.WebHeads)
      }
      assertWithMessage("Minimize behavior enabled in $name").that(SettingsRules.isEnabled(MINIMIZE_BEHAVIOR, set))
        .isEqualTo(mode != BrowsingMode.NativeBubbles)
      assertWithMessage("web heads note in $name").that(SettingsRules.showsOutsideWebHeadsNotice(set))
        .isEqualTo(mode != BrowsingMode.WebHeads)
      assertWithMessage("Minimize behavior summary in $name").that(SettingsRules.summaryOverride(MINIMIZE_BEHAVIOR, set))
        .isEqualTo(if (mode == BrowsingMode.NativeBubbles) R.string.minimize_always_opens_bubble else null)
    }

    val nativeBubbles = stored.first { it.first == "native bubbles" }.second
    listOf(PREFERRED_ACTION, ANIMATION_TYPE, WEB_HEAD_SPAWN, WEB_HEAD_SIZE, ARTICLE_THEME).forEach { key ->
      assertWithMessage("$key summary in native bubbles").that(SettingsRules.summaryOverride(key, nativeBubbles)).isNull()
    }
  }

  @Test
  fun mergeTabsOffClearsAggressiveLoadingWhileItIsInEffect() {
    val result = SettingsRules.change(MERGE_TABS, false, values(WEB_HEAD_ENABLED to true, AGGRESSIVE_LOADING to true), true)
    assertThat(result.writes).containsExactly(MERGE_TABS, false, AGGRESSIVE_LOADING, false)
    assertThat(result.dialogs).containsExactly(SettingsDialog.MergeTabsOff)
  }

  @Test
  fun mergeTabsOffClearsAStoredAggressiveLoadingInEveryMode() {
    listOf(
      "slide over" to values(WEB_HEAD_ENABLED to false, NATIVE_BUBBLES to false),
      "native bubbles" to values(WEB_HEAD_ENABLED to false, NATIVE_BUBBLES to true),
    ).forEach { (name, mode) ->
      val on = SettingsRules.change(MERGE_TABS, false, mode.with(AGGRESSIVE_LOADING to true), true)
      assertWithMessage("writes in $name").that(on.writes).containsExactly(MERGE_TABS, false, AGGRESSIVE_LOADING, false)
      assertWithMessage("dialogs in $name").that(on.dialogs).containsExactly(SettingsDialog.MergeTabsOff)

      val off = SettingsRules.change(MERGE_TABS, false, mode.with(AGGRESSIVE_LOADING to false), true)
      assertWithMessage("writes without the flag in $name").that(off.writes).containsExactly(MERGE_TABS, false)
      assertWithMessage("dialogs without the flag in $name").that(off.dialogs).isEmpty()
    }
  }

  @Test
  fun mergeTabsOffNeverLeavesAStoredAggressiveLoading() {
    for (webHeads in listOf(false, true)) for (bubbles in listOf(false, true)) for (minimize in listOf("1", "2", null)) {
      val stored = values(WEB_HEAD_ENABLED to webHeads, NATIVE_BUBBLES to bubbles, MINIMIZE_BEHAVIOR to minimize, AGGRESSIVE_LOADING to true)
      val after = stored.with(SettingsRules.change(MERGE_TABS, false, stored, true).writes)
      assertWithMessage("aggressive loading after merge tabs off, web heads $webHeads, bubbles $bubbles, minimize $minimize")
        .that(after.bool(AGGRESSIVE_LOADING)).isFalse()
    }
  }

  @Test
  fun webHeadRowsTakeInputInSlideOverWhenMinimizeOpensAWebHead() {
    val slideOverToHead = values(WEB_HEAD_ENABLED to false, NATIVE_BUBBLES to false, MINIMIZE_BEHAVIOR to "2")
    listOf(WEB_HEADS_COLOR, WEB_HEAD_SPAWN, WEB_HEAD_SIZE, WEB_HEAD_CLOSE_ON_OPEN).forEach { key ->
      assertWithMessage("$key in slide over minimizing to a web head").that(SettingsRules.isEnabled(key, slideOverToHead)).isTrue()
    }
    assertThat(SettingsRules.isEnabled(AGGRESSIVE_LOADING, slideOverToHead)).isFalse()
    assertThat(SettingsRules.showsOutsideWebHeadsNotice(slideOverToHead)).isFalse()
    assertThat(SettingsRules.browsingOptionsWebHeadsNotice(slideOverToHead)).isEqualTo(R.string.aggressive_loading_only_in_web_heads)

    listOf(
      "slide over minimizing to the app" to values(WEB_HEAD_ENABLED to false, NATIVE_BUBBLES to false, MINIMIZE_BEHAVIOR to "1"),
      "native bubbles with minimize to a web head stored" to values(WEB_HEAD_ENABLED to false, NATIVE_BUBBLES to true, MINIMIZE_BEHAVIOR to "2"),
    ).forEach { (name, set) ->
      listOf(WEB_HEADS_COLOR, WEB_HEAD_SPAWN, WEB_HEAD_SIZE, WEB_HEAD_CLOSE_ON_OPEN, AGGRESSIVE_LOADING).forEach { key ->
        assertWithMessage("$key in $name").that(SettingsRules.isEnabled(key, set)).isFalse()
      }
      assertWithMessage("look and feel note in $name").that(SettingsRules.showsOutsideWebHeadsNotice(set)).isTrue()
      assertWithMessage("browsing options note in $name").that(SettingsRules.browsingOptionsWebHeadsNotice(set))
        .isEqualTo(R.string.only_used_in_web_heads_mode)
    }
    assertThat(SettingsRules.browsingOptionsWebHeadsNotice(values(WEB_HEAD_ENABLED to true))).isNull()
  }

  @Test
  fun aggressiveLoadingTakesInputOnlyWhereCloseOnOpenDoes() {
    for (webHeads in listOf(false, true)) for (bubbles in listOf(false, true)) for (minimize in listOf("1", "2", null)) {
      val set = values(WEB_HEAD_ENABLED to webHeads, NATIVE_BUBBLES to bubbles, MINIMIZE_BEHAVIOR to minimize)
      val name = "web heads $webHeads, bubbles $bubbles, minimize $minimize"
      if (SettingsRules.isEnabled(AGGRESSIVE_LOADING, set)) {
        assertWithMessage("close on open with aggressive loading, $name").that(SettingsRules.isEnabled(WEB_HEAD_CLOSE_ON_OPEN, set)).isTrue()
      }
      listOf(WEB_HEADS_COLOR, WEB_HEAD_SPAWN, WEB_HEAD_SIZE, WEB_HEAD_CLOSE_ON_OPEN).forEach { key ->
        assertWithMessage("$key, $name").that(SettingsRules.isEnabled(key, set)).isEqualTo(SettingsRules.webHeadRowsInUse(set))
      }
    }
  }

  @Test
  fun aggressiveLoadingTurnsMergeTabsOn() {
    val result = SettingsRules.change(AGGRESSIVE_LOADING, true, values(MERGE_TABS to false), true)
    assertThat(result.writes).containsExactly(AGGRESSIVE_LOADING, true, MERGE_TABS, true)
    assertThat(result.dialogs).containsExactly(SettingsDialog.AggressiveLoadingNeedsMergeTabs)
    assertThat(SettingsRules.change(AGGRESSIVE_LOADING, true, values(MERGE_TABS to true), true).dialogs).isEmpty()
  }

  @Test
  fun ampOutsideWebHeadsWarnsAndAmpWithArticleExplains() {
    assertThat(SettingsRules.change(AMP_MODE, true, values(WEB_HEAD_ENABLED to false), true).dialogs)
      .containsExactly(SettingsDialog.AmpOutsideWebHeads)
    assertThat(SettingsRules.change(AMP_MODE, true, values(NATIVE_BUBBLES to true), true).dialogs)
      .containsExactly(SettingsDialog.AmpOutsideWebHeads)
    assertThat(SettingsRules.change(AMP_MODE, true, values(WEB_HEAD_ENABLED to true, ARTICLE_MODE to true), true).dialogs)
      .containsExactly(SettingsDialog.AmpAndArticle)
    assertThat(SettingsRules.change(AMP_MODE, true, values(WEB_HEAD_ENABLED to false, ARTICLE_MODE to true), true).dialogs)
      .containsExactly(SettingsDialog.AmpOutsideWebHeads, SettingsDialog.AmpAndArticle).inOrder()
    assertThat(SettingsRules.change(ARTICLE_MODE, true, values(AMP_MODE to true), true).dialogs)
      .containsExactly(SettingsDialog.AmpAndArticle)
    assertThat(SettingsRules.change(ARTICLE_MODE, true, values(AMP_MODE to false), true).dialogs).isEmpty()
  }

  @Test
  fun slideOverTurnsBothModesOff() {
    val result = SettingsRules.chooseMode(BrowsingMode.SlideOver, overlayGranted = true, notificationsAllowed = true)
    assertThat(result.writes).containsExactly(NATIVE_BUBBLES, false, WEB_HEAD_ENABLED, false)
    assertThat(result.dialogs).isEmpty()
  }

  @Test
  fun webHeadsWithoutTheOverlayPermissionExplainAndStayOff() {
    for (notificationsAllowed in listOf(true, false)) {
      val result = SettingsRules.chooseMode(BrowsingMode.WebHeads, overlayGranted = false, notificationsAllowed = notificationsAllowed)
      // Nothing is written before the person answers the explainer, so native bubbles stay on.
      assertWithMessage("writes, notifications allowed $notificationsAllowed").that(result.writes).isEmpty()
      assertThat(result.dialogs).containsExactly(SettingsDialog.OverlayPermission)
    }
  }

  @Test
  fun aGrantAfterTheExplainerTurnsNativeBubblesOffAndARefusalKeepsThem() {
    val nativeBubbles = values(WEB_HEAD_ENABLED to false, NATIVE_BUBBLES to true)

    val refused = nativeBubbles.with(SettingsRules.chooseMode(BrowsingMode.WebHeads, overlayGranted = false, notificationsAllowed = true).writes)
    assertThat(SettingsRules.selectedMode(refused)).isEqualTo(BrowsingMode.NativeBubbles)

    val granted = refused.with(SettingsRules.overlayGranted(notificationsAllowed = true).writes)
    assertThat(granted.bool(WEB_HEAD_ENABLED)).isTrue()
    assertThat(granted.bool(NATIVE_BUBBLES)).isFalse()
  }

  @Test
  fun webHeadsWithThePermissionTurnOnAndAskForNotifications() {
    val result = SettingsRules.chooseMode(BrowsingMode.WebHeads, overlayGranted = true, notificationsAllowed = false)
    assertThat(result.writes).containsExactly(NATIVE_BUBBLES, false, WEB_HEAD_ENABLED, true)
    assertThat(result.dialogs).containsExactly(SettingsDialog.NotificationPermission(forBubbles = false))
    assertThat(SettingsRules.overlayGranted(notificationsAllowed = true).dialogs).isEmpty()
  }

  @Test
  fun nativeBubblesWarnFirstThenAskForNotifications() {
    val result = SettingsRules.chooseMode(BrowsingMode.NativeBubbles, overlayGranted = false, notificationsAllowed = false)
    assertThat(result.writes).containsExactly(NATIVE_BUBBLES, true, WEB_HEAD_ENABLED, false)
    assertThat(result.dialogs).containsExactly(SettingsDialog.NativeBubblesWarning)
    assertThat(SettingsRules.afterBubblesWarning(notificationsAllowed = false))
      .containsExactly(SettingsDialog.NotificationPermission(forBubbles = true))
    assertThat(SettingsRules.afterBubblesWarning(notificationsAllowed = true)).isEmpty()
  }

  @Test
  fun afterTheWarningABubbleSettingThatIsNotAllIsExplained() {
    for (setting in BubbleSetting.entries) {
      val explained = setting in setOf(BubbleSetting.SELECTED, BubbleSetting.NONE, BubbleSetting.DEVICE_OFF)
      val explainer = listOfNotNull(SettingsDialog.BubbleSettingExplainer(setting).takeIf { explained })
      assertThat(SettingsRules.afterBubblesWarning(notificationsAllowed = true, bubbleSetting = setting))
        .containsExactlyElementsIn(explainer).inOrder()
      assertThat(SettingsRules.afterBubblesWarning(notificationsAllowed = false, bubbleSetting = setting))
        .containsExactlyElementsIn(listOf(SettingsDialog.NotificationPermission(forBubbles = true)) + explainer).inOrder()
    }
  }

  @Test
  fun theSelectedModeReadsWebHeadsFirst() {
    assertThat(SettingsRules.selectedMode(none)).isEqualTo(BrowsingMode.SlideOver)
    assertThat(SettingsRules.selectedMode(values(NATIVE_BUBBLES to true))).isEqualTo(BrowsingMode.NativeBubbles)
    assertThat(SettingsRules.selectedMode(values(WEB_HEAD_ENABLED to true, NATIVE_BUBBLES to true))).isEqualTo(BrowsingMode.WebHeads)
  }

  @Test
  fun everyPairOfStoredSwitchesResolvesToExactlyOneMode() {
    val table = mapOf(
      (false to false) to BrowsingMode.SlideOver,
      (true to false) to BrowsingMode.WebHeads,
      (false to true) to BrowsingMode.NativeBubbles,
      (true to true) to BrowsingMode.WebHeads,
    )
    table.forEach { (switches, mode) ->
      val (webHeads, nativeBubbles) = switches
      assertThat(BrowsingMode.resolve(webHeads = webHeads, nativeBubbles = nativeBubbles)).isEqualTo(mode)
      assertThat(SettingsRules.selectedMode(values(WEB_HEAD_ENABLED to webHeads, NATIVE_BUBBLES to nativeBubbles)))
        .isEqualTo(mode)
    }
  }

  @Test
  fun theSheetOptionShowsOnlyUnderSlideOver() {
    assertThat(SettingsRules.isVisible(CUSTOM_TAB_SHEET, none)).isTrue()
    assertThat(SettingsRules.isVisible(CUSTOM_TAB_SHEET, values(WEB_HEAD_ENABLED to true))).isFalse()
    assertThat(SettingsRules.isVisible(CUSTOM_TAB_SHEET, values(NATIVE_BUBBLES to true))).isFalse()
  }

  @Test
  fun theSideSheetOptionShowsOnlyUnderSlideOverWhileTheSheetIsOn() {
    assertThat(SettingsRules.isVisible(CUSTOM_TAB_SIDE_SHEET, values(CUSTOM_TAB_SHEET to false))).isFalse()
    assertThat(SettingsRules.isVisible(CUSTOM_TAB_SIDE_SHEET, values(CUSTOM_TAB_SHEET to true))).isTrue()
    assertThat(SettingsRules.isVisible(CUSTOM_TAB_SIDE_SHEET, values(CUSTOM_TAB_SHEET to true, WEB_HEAD_ENABLED to true))).isFalse()
    assertThat(SettingsRules.isVisible(CUSTOM_TAB_SIDE_SHEET, values(CUSTOM_TAB_SHEET to true, NATIVE_BUBBLES to true))).isFalse()
  }

  @Test
  fun turningTheSheetOnStoresTheSideSheetOptionToo() {
    val result = SettingsRules.change(CUSTOM_TAB_SHEET, true, values(CUSTOM_TAB_SIDE_SHEET to true), true)
    assertThat(result.writes).containsExactly(CUSTOM_TAB_SHEET, true, CUSTOM_TAB_SIDE_SHEET, true)
    assertThat(result.dialogs).isEmpty()
  }

  @Test
  fun turningTheSheetOnKeepsAnEarlierSideSheetChoice() {
    val result = SettingsRules.change(CUSTOM_TAB_SHEET, true, values(CUSTOM_TAB_SIDE_SHEET to false), true)
    assertThat(result.writes).containsExactly(CUSTOM_TAB_SHEET, true, CUSTOM_TAB_SIDE_SHEET, false)
  }

  @Test
  fun turningTheSheetOffWritesOnlyItself() {
    val result = SettingsRules.change(CUSTOM_TAB_SHEET, false, values(CUSTOM_TAB_SHEET to true, CUSTOM_TAB_SIDE_SHEET to true), true)
    assertThat(result.writes).containsExactly(CUSTOM_TAB_SHEET, false)
    assertThat(result.dialogs).isEmpty()
  }
}
