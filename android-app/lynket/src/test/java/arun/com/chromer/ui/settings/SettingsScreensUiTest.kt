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
import android.net.Uri
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.browsing.providerselection.ModernProviderSelectionViewModel.ProviderSelectionUiState
import arun.com.chromer.data.apps.model.Provider
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.navigation.LynketKey
import arun.com.chromer.ui.providerselection.ProviderSelectionContent
import arun.com.chromer.ui.settings.SettingsKeyTable.AGGRESSIVE_LOADING
import arun.com.chromer.ui.settings.SettingsKeyTable.CUSTOM_TAB_SHEET
import arun.com.chromer.ui.settings.SettingsKeyTable.CUSTOM_TAB_SIDE_SHEET
import arun.com.chromer.ui.settings.SettingsKeyTable.ANIMATION_SPEED
import arun.com.chromer.ui.settings.SettingsKeyTable.ANIMATION_TYPE
import arun.com.chromer.ui.settings.SettingsKeyTable.DYNAMIC_COLOR
import arun.com.chromer.ui.settings.SettingsKeyTable.DYNAMIC_COLOR_APP
import arun.com.chromer.ui.settings.SettingsKeyTable.MINIMIZE_BEHAVIOR
import arun.com.chromer.ui.settings.SettingsKeyTable.NATIVE_BUBBLES
import arun.com.chromer.ui.settings.SettingsKeyTable.PREFERRED_ACTION
import arun.com.chromer.ui.settings.SettingsKeyTable.THEME_MODE
import arun.com.chromer.ui.settings.SettingsKeyTable.TOOLBAR_COLOR
import arun.com.chromer.ui.settings.SettingsKeyTable.TOOLBAR_COLOR_PREF
import arun.com.chromer.ui.settings.SettingsKeyTable.WEB_HEADS_COLOR
import arun.com.chromer.ui.settings.SettingsKeyTable.WEB_HEAD_CLOSE_ON_OPEN
import arun.com.chromer.ui.settings.SettingsKeyTable.WEB_HEAD_ENABLED
import arun.com.chromer.ui.settings.SettingsKeyTable.WEB_HEAD_SIZE
import arun.com.chromer.ui.settings.SettingsKeyTable.WEB_HEAD_SPAWN
import arun.com.chromer.ui.settings.components.SettingsScaffold
import arun.com.chromer.ui.settings.components.hexOf
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Each settings screen: its rows, the rows that follow another, and where each row leads. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SettingsScreensUiTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val context: Application get() = ApplicationProvider.getApplicationContext()
  private val defaults: SettingsValues get() = SettingsValues.from(emptyPreferences(), context)
  private val writes = mutableListOf<Pair<String, Any?>>()
  private val opened = mutableListOf<LynketKey>()

  private fun show(content: @Composable () -> Unit) {
    composeRule.setContent { ChromerTheme(themeMode = ThemeMode.Light) { content() } }
    composeRule.waitForIdle()
  }

  private fun row(tag: String): SemanticsNodeInteraction {
    composeRule.onNodeWithTag("settings-list").performScrollToNode(hasTestTag(tag))
    return composeRule.onNodeWithTag(tag)
  }

  private fun string(id: Int) = context.getString(id)

  // Settings root

  @Test
  fun theRootShowsTheDefaultBrowserCardOnlyWhenNeeded() {
    show { SettingsRootContent(showDefaultBrowserCard = true, version = "1.0", onBack = {}, onSetDefault = {}, onOpen = { opened += it }) }
    composeRule.onNodeWithTag("default-browser-card").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w411dp-h400dp")
  fun theCardIsInViewWhenItAppearsFirstOrOnReturn() {
    var card by mutableStateOf(false)
    show { SettingsRootContent(showDefaultBrowserCard = card, version = "1.0", onBack = {}, onSetDefault = {}, onOpen = {}) }
    // The default is read after the first frame, so the card comes one frame later.
    card = true
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("default-browser-card").assertIsDisplayed()

    // Lynket was made the default and then not any more: back on the screen, the card shows again.
    row("row-about")
    card = false
    composeRule.waitForIdle()
    card = true
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("default-browser-card").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w411dp-h400dp")
  fun aReturnFromASubScreenKeepsThePlaceWhenTheCardWasShown() {
    var onScreen by mutableStateOf(true)
    lateinit var list: LazyListState
    show {
      val holder = rememberSaveableStateHolder()
      if (onScreen) {
        holder.SaveableStateProvider("settings") {
          list = rememberLazyListState()
          SettingsRootContent(showDefaultBrowserCard = true, version = "1.0", onBack = {}, onSetDefault = {}, onOpen = {}, listState = list)
        }
      }
    }
    row("row-about")
    composeRule.waitForIdle()
    val place = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
    assertThat(place).isNotEqualTo(0 to 0)

    // A sub-screen covers the root, then Back shows it again with the card still needed.
    onScreen = false
    composeRule.waitForIdle()
    onScreen = true
    composeRule.waitForIdle()
    assertThat(list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset).isEqualTo(place)
  }

  @Test
  fun theRootGroupsOpenTheirScreens() {
    show { SettingsRootContent(showDefaultBrowserCard = false, version = "1.0", onBack = {}, onSetDefault = {}, onOpen = { opened += it }) }
    composeRule.onNodeWithTag("default-browser-card").assertDoesNotExist()
    row("row-browsing-mode").performClick()
    row("row-look-and-feel").performClick()
    row("row-browsing-options").performClick()
    row("row-about").performClick()
    assertThat(opened).containsExactly(
      LynketKey.BrowsingMode, LynketKey.LookAndFeel, LynketKey.BrowsingOptions, LynketKey.About,
    ).inOrder()
  }

  // Browsing mode

  @Test
  fun browsingModeSelectsTheStoredMode() {
    val modes = mutableListOf<BrowsingMode>()
    show {
      BrowsingModeContent(defaults.with(WEB_HEAD_ENABLED to true), showNativeBubbles = true, onBack = {}, onMode = { modes += it }, onSet = { _, _ -> })
    }
    row("mode-web-heads").assertIsSelected()
    row("mode-native-bubbles").performClick()
    row("mode-slide-over").performClick()
    assertThat(modes).containsExactly(BrowsingMode.NativeBubbles, BrowsingMode.SlideOver).inOrder()
  }

  @Test
  fun nativeBubblesAreHiddenBeforeAndroid10() {
    show { BrowsingModeContent(defaults, showNativeBubbles = false, onBack = {}, onMode = {}, onSet = { _, _ -> }) }
    composeRule.onNodeWithTag("mode-native-bubbles").assertDoesNotExist()
    row("mode-slide-over").assertIsSelected()
  }

  @Test
  fun loadFasterSwitchesWriteTheirKeys() {
    show { BrowsingModeContent(defaults, showNativeBubbles = true, onBack = {}, onMode = {}, onSet = { k, v -> writes += k to v }) }
    row("row-${SettingsKeyTable.AMP_MODE}").assertIsOff().performClick()
    row("row-${SettingsKeyTable.ARTICLE_MODE}").performClick()
    assertThat(writes).containsExactly(SettingsKeyTable.AMP_MODE to true, SettingsKeyTable.ARTICLE_MODE to true).inOrder()
  }

  // Browsing mode: the sheet options of slide over

  private val sheetRow = "row-$CUSTOM_TAB_SHEET"
  private val sideSheetRow = "row-$CUSTOM_TAB_SIDE_SHEET"

  private fun browsingMode(values: SettingsValues) = show {
    BrowsingModeContent(values, showNativeBubbles = true, onBack = {}, onMode = {}, onSet = { k, v -> writes += k to v })
  }

  private fun top(tag: String) = row(tag).getUnclippedBoundsInRoot().top

  @Test
  fun slideOverShowsTheSheetOptionOffAndKeepsEveryModeInItsPlace() {
    browsingMode(defaults)
    row("mode-slide-over").assertIsSelected()
    row(sheetRow).assertIsDisplayed().assertIsOff()
    composeRule.onNodeWithTag(sideSheetRow).assertDoesNotExist()
    val tops = listOf("mode-slide-over", sheetRow, "mode-web-heads", "mode-native-bubbles").map(::top)
    assertThat(tops).isInStrictOrder()
  }

  @Test
  fun theSheetOnShowsTheSideSheetOptionOnBetweenItAndWebHeads() {
    browsingMode(slideOver.with(CUSTOM_TAB_SHEET to true))
    row(sheetRow).assertIsOn()
    row(sideSheetRow).assertIsDisplayed().assertIsOn()
    assertThat(top(sideSheetRow)).isGreaterThan(top(sheetRow))
    assertThat(top(sideSheetRow)).isLessThan(top("mode-web-heads"))
  }

  @Test
  fun webHeadsHideBothSheetOptions() {
    browsingMode(webHeads.with(CUSTOM_TAB_SHEET to true))
    row("mode-web-heads").assertIsSelected()
    composeRule.onNodeWithTag(sheetRow).assertDoesNotExist()
    composeRule.onNodeWithTag(sideSheetRow).assertDoesNotExist()
  }

  @Test
  fun nativeBubblesHideBothSheetOptions() {
    browsingMode(nativeBubbles.with(CUSTOM_TAB_SHEET to true))
    row("mode-native-bubbles").assertIsSelected()
    composeRule.onNodeWithTag(sheetRow).assertDoesNotExist()
    composeRule.onNodeWithTag(sideSheetRow).assertDoesNotExist()
  }

  @Test
  fun aTapOnTheSheetOptionTurnsItOn() {
    browsingMode(defaults)
    row(sheetRow).performClick()
    assertThat(writes).containsExactly(CUSTOM_TAB_SHEET to true)
  }

  @Test
  fun bothSheetOptionsSitIndentedUnderSlideOver() {
    browsingMode(slideOver.with(CUSTOM_TAB_SHEET to true))
    val slideOverLeft = row("mode-slide-over").getUnclippedBoundsInRoot().left
    listOf(
      sheetRow to string(R.string.custom_tab_sheet_title),
      sideSheetRow to string(R.string.custom_tab_side_sheet_title),
    ).forEach { (tag, title) ->
      val rowBounds = row(tag).getUnclippedBoundsInRoot()
      assertThat(rowBounds.left).isEqualTo(slideOverLeft)
      val titleLeft = composeRule.onNodeWithText(title, useUnmergedTree = true).getUnclippedBoundsInRoot().left
      // The 40 dp indent comes before the list item's own start padding.
      assertThat(titleLeft - rowBounds.left).isAtLeast(40.dp + 16.dp)
    }
  }

  @Test
  fun theSheetOptionsShowTheirTitlesAndSummaries() {
    browsingMode(slideOver.with(CUSTOM_TAB_SHEET to true))
    row(sheetRow)
      .assertTextContains("Open as a sheet")
      .assertTextContains("Pages open over the app you came from. Drag up for full screen.")
    row(sideSheetRow)
      .assertTextContains("Side sheet on wide screens")
      .assertTextContains("On a wide screen, such as a tablet or an unfolded phone, pages open at the side.")
  }

  // Look and feel

  private fun lookAndFeel(values: SettingsValues, wallpaper: Boolean = true, openList: String? = null, openColour: String? = null) = show {
    LookAndFeelContent(values, wallpaper, onBack = {}, onSet = { k, v -> writes += k to v }, openList = openList, openColour = openColour)
  }

  @Test
  fun themeChipsWriteTheMode() {
    lookAndFeel(defaults)
    row("theme-dark").performClick()
    row("theme-black").performClick()
    assertThat(writes).containsExactly(THEME_MODE to ThemeMode.Dark.ordinal, THEME_MODE to ThemeMode.Black.ordinal).inOrder()
  }

  @Test
  fun wallpaperColoursShowOnlyWhereAvailable() {
    lookAndFeel(defaults, wallpaper = false)
    composeRule.onNodeWithTag("row-${SettingsKeyTable.USE_WALLPAPER_COLOURS}").assertDoesNotExist()
  }

  @Test
  fun colouredToolbarOffDisablesItsRows() {
    lookAndFeel(defaults.with(TOOLBAR_COLOR_PREF to false))
    // The toolbar colour colours the whole app, so it stays changeable; dynamic colour follows the switch.
    row("row-$TOOLBAR_COLOR").assertIsEnabled()
    row("row-$DYNAMIC_COLOR").assertIsNotEnabled()
  }

  @Test
  fun theToolbarColourOpensItsSheetWithTheSwitchOff() {
    lookAndFeel(defaults.with(TOOLBAR_COLOR_PREF to false))
    row("row-$TOOLBAR_COLOR").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("colour-sheet").assertExists()
  }

  @Test
  fun colouredToolbarOnEnablesItsRows() {
    lookAndFeel(defaults.with(TOOLBAR_COLOR_PREF to true))
    row("row-$TOOLBAR_COLOR").assertIsEnabled()
    row("row-$DYNAMIC_COLOR").assertIsEnabled()
  }

  @Test
  fun dynamicColourBoxesShowOnlyWhileItIsOn() {
    lookAndFeel(defaults.with(TOOLBAR_COLOR_PREF to true, DYNAMIC_COLOR to false))
    composeRule.onNodeWithTag("row-$DYNAMIC_COLOR_APP").assertDoesNotExist()
  }

  @Test
  fun dynamicColourBoxesWriteTheirKeys() {
    lookAndFeel(defaults.with(TOOLBAR_COLOR_PREF to true, DYNAMIC_COLOR to true))
    row("row-$DYNAMIC_COLOR_APP").assertIsOff().performClick()
    assertThat(writes).containsExactly(DYNAMIC_COLOR_APP to true)
  }

  @Test
  fun noAnimationDisablesTheSpeed() {
    lookAndFeel(defaults.with(ANIMATION_TYPE to 0))
    row("row-$ANIMATION_SPEED").assertIsNotEnabled()
  }

  // The web head rows in each browsing mode

  private val nativeBubbles: SettingsValues get() = defaults.with(WEB_HEAD_ENABLED to false, NATIVE_BUBBLES to true)
  private val slideOver: SettingsValues get() = defaults.with(WEB_HEAD_ENABLED to false, NATIVE_BUBBLES to false)
  private val webHeads: SettingsValues get() = defaults.with(WEB_HEAD_ENABLED to true, NATIVE_BUBBLES to false)

  /** The label of the stored choice of a list setting, as its row shows it. */
  private fun choiceLabel(values: SettingsValues, key: String, labels: Int, keys: Int): String {
    val index = context.resources.getStringArray(keys).indexOf(values.values[key].toString())
    return context.resources.getStringArray(labels)[index]
  }

  /** The whole note shows under the Web heads label, so a cut-off note fails. */
  private fun assertTheWebHeadsNoteShows() {
    composeRule.onNodeWithTag("group-note").assertTextEquals(string(R.string.only_used_in_web_heads_mode))
  }

  /** The row is grey, reads as disabled with [summary], and a tap writes nothing and opens nothing. */
  private fun assertGreyRow(key: String, summary: String) {
    row("row-$key").assertIsNotEnabled().assertTextContains(summary).performClick()
    composeRule.waitForIdle()
    assertThat(writes).isEmpty()
    composeRule.onNodeWithTag("list-dialog").assertDoesNotExist()
    composeRule.onNodeWithTag("colour-hex").assertDoesNotExist()
  }

  private fun assertLookAndFeelWebHeadRowsAreGreyUnderTheNote(values: SettingsValues) {
    lookAndFeel(values)
    assertGreyRow(WEB_HEADS_COLOR, hexOf(values.int(WEB_HEADS_COLOR)))
    assertGreyRow(WEB_HEAD_SPAWN, choiceLabel(values, WEB_HEAD_SPAWN, R.array.webHeadsSpawnValues, R.array.webHeadsSpawnKeys))
    assertGreyRow(WEB_HEAD_SIZE, choiceLabel(values, WEB_HEAD_SIZE, R.array.webHeadsSizeValues, R.array.webHeadsSizeKeys))
    assertTheWebHeadsNoteShows()
  }

  private fun assertBrowsingOptionsWebHeadRowsAreGreyUnderTheNote(values: SettingsValues) {
    browsingOptions(values)
    assertGreyRow(AGGRESSIVE_LOADING, string(R.string.aggressive_background_loading_desc))
    assertGreyRow(WEB_HEAD_CLOSE_ON_OPEN, string(R.string.web_close_on_open_desc))
    assertTheWebHeadsNoteShows()
  }

  @Test
  fun lookAndFeelWebHeadRowsAreGreyUnderTheNoteInNativeBubbleMode() =
    assertLookAndFeelWebHeadRowsAreGreyUnderTheNote(nativeBubbles)

  @Test
  fun lookAndFeelWebHeadRowsAreGreyUnderTheNoteInSlideOverMode() =
    assertLookAndFeelWebHeadRowsAreGreyUnderTheNote(slideOver)

  @Test
  fun browsingOptionsWebHeadRowsAreGreyUnderTheNoteInNativeBubbleMode() =
    assertBrowsingOptionsWebHeadRowsAreGreyUnderTheNote(nativeBubbles)

  @Test
  fun browsingOptionsWebHeadRowsAreGreyUnderTheNoteInSlideOverMode() =
    assertBrowsingOptionsWebHeadRowsAreGreyUnderTheNote(slideOver)

  @Test
  fun lookAndFeelWebHeadRowsTakeInputInSlideOverWhenMinimizeOpensAWebHead() {
    lookAndFeel(slideOver.with(MINIMIZE_BEHAVIOR to minimizeToWebHead))
    row("row-$WEB_HEADS_COLOR").assertIsEnabled()
    row("row-$WEB_HEAD_SPAWN").assertIsEnabled()
    row("row-$WEB_HEAD_SIZE").assertIsEnabled()
    composeRule.onAllNodesWithTag("group-note").assertCountEquals(0)
    row("row-$WEB_HEAD_SIZE").performClick()
    composeRule.onNodeWithTag("list-dialog").assertIsDisplayed()
  }

  @Test
  fun browsingOptionsTakeCloseOnOpenInSlideOverWhenMinimizeOpensAWebHead() {
    browsingOptions(slideOver.with(MINIMIZE_BEHAVIOR to minimizeToWebHead))
    row("row-$AGGRESSIVE_LOADING").assertIsNotEnabled()
    composeRule.onNodeWithTag("group-note").assertTextEquals(string(R.string.aggressive_loading_only_in_web_heads))
    row("row-$WEB_HEAD_CLOSE_ON_OPEN").assertIsEnabled().performClick()
    assertThat(writes.single().first).isEqualTo(WEB_HEAD_CLOSE_ON_OPEN)
  }

  @Test
  fun lookAndFeelWebHeadRowsTakeInputWithNoNoteInWebHeadsMode() {
    lookAndFeel(webHeads)
    row("row-$WEB_HEADS_COLOR").assertIsEnabled()
    row("row-$WEB_HEAD_SPAWN").assertIsEnabled()
    row("row-$WEB_HEAD_SIZE").assertIsEnabled()
    composeRule.onAllNodesWithTag("group-note").assertCountEquals(0)
    row("row-$WEB_HEAD_SIZE").performClick()
    composeRule.onNodeWithTag("list-dialog").assertIsDisplayed()
  }

  @Test
  fun aListRowOpensItsChoicesAndWritesTheStoredValue() {
    lookAndFeel(defaults, openList = PREFERRED_ACTION)
    composeRule.onNodeWithTag("list-dialog").assertIsDisplayed()
    composeRule.onNodeWithText(context.resources.getStringArray(R.array.actionValues)[1]).performClick()
    assertThat(writes).containsExactly(PREFERRED_ACTION to context.resources.getStringArray(R.array.actionKeys)[1].toInt())
  }

  @Test
  fun theColourSheetRejectsABadHexAndWritesAGoodOne() {
    lookAndFeel(defaults.with(TOOLBAR_COLOR_PREF to true), openColour = TOOLBAR_COLOR)
    composeRule.onNodeWithTag("colour-hex").performTextReplacement("#12")
    composeRule.onNodeWithTag("colour-done").assertIsNotEnabled()
    composeRule.onNodeWithTag("colour-hex").performTextReplacement("#3F51B5")
    // The sheet may still be settling, so the button is pressed through its click action.
    composeRule.onNodeWithTag("colour-done").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
    composeRule.waitForIdle()
    assertThat(writes).containsExactly(TOOLBAR_COLOR to 0xFF3F51B5.toInt())
  }

  // Browsing options

  private fun browsingOptions(values: SettingsValues, labels: AppLabels? = AppLabels(providerPackage = "com.android.chrome", providerName = "Chrome")) = show {
    BrowsingOptionsContent(values, labels, onBack = {}, onSet = { k, v -> writes += k to v }, onOpen = { opened += it }, onPickApp = { writes += "pick" to it })
  }

  @Test
  fun browsingOptionsLinkToTheProviderAndPerAppSettings() {
    browsingOptions(defaults)
    row("row-${SettingsKeyTable.PREFERRED_PACKAGE}").performClick()
    row("row-${SettingsKeyTable.PER_APP_LINK}").performClick()
    assertThat(opened).containsExactly(LynketKey.ProviderSelection, LynketKey.PerApp).inOrder()
  }

  @Test
  fun appRowsOpenThePicker() {
    browsingOptions(defaults)
    row("row-${SettingsKeyTable.SECONDARY_BROWSER}").performClick()
    row("row-${SettingsKeyTable.FAV_SHARE}").performClick()
    assertThat(writes).containsExactly("pick" to SettingsKeyTable.SECONDARY_BROWSER, "pick" to SettingsKeyTable.FAV_SHARE).inOrder()
  }

  @Test
  fun aMissingProviderReadsNotFound() {
    browsingOptions(defaults, labels = AppLabels())
    row("row-${SettingsKeyTable.PREFERRED_PACKAGE}")
    composeRule.onNodeWithText(string(R.string.not_found)).assertExists()
  }

  @Test
  fun appNamesReadAsLoadingNotMissingWhileTheyLoad() {
    var error = Color.Unspecified
    show {
      error = MaterialTheme.colorScheme.error
      BrowsingOptionsContent(defaults, null, onBack = {}, onSet = { _, _ -> }, onOpen = {}, onPickApp = {})
    }
    composeRule.onNodeWithTag("settings-list").performScrollToNode(hasTestTag("row-${SettingsKeyTable.FAV_SHARE}"))
    composeRule.onAllNodes(hasText(string(R.string.not_found))).assertCountEquals(0)
    composeRule.onAllNodes(hasText(string(R.string.not_set))).assertCountEquals(0)
    composeRule.onAllNodes(hasText(string(R.string.loading)), useUnmergedTree = true).assertCountEquals(3)
    listOf(SettingsKeyTable.PREFERRED_PACKAGE, SettingsKeyTable.SECONDARY_BROWSER, SettingsKeyTable.FAV_SHARE).forEach { key ->
      row("row-$key").assertTextContains(string(R.string.loading)).assertIsEnabled()
    }
    // The provider row's name is not drawn in the error colour while it loads.
    row("row-${SettingsKeyTable.PREFERRED_PACKAGE}")
    val layouts = mutableListOf<TextLayoutResult>()
    composeRule.onAllNodes(hasText(string(R.string.loading)), useUnmergedTree = true)[0]
      .fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
    assertThat(layouts).isNotEmpty()
    assertThat(layouts.single().layoutInput.style.color).isNotEqualTo(error)
  }

  @Test
  fun aFailedWriteShowsItsMessage() {
    val failures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    show {
      val snackbar = remember { SnackbarHostState() }
      WriteFailureMessages(failures, snackbar)
      SettingsScaffold(title = "Look and feel", onBack = {}, snackbarHostState = snackbar) { }
    }
    failures.tryEmit(Unit)
    composeRule.waitUntil(5_000) {
      composeRule.onAllNodes(hasText(string(R.string.setting_not_saved))).fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText(string(R.string.setting_not_saved)).assertIsDisplayed()
  }

  @Test
  fun webHeadOptionsWriteWithWebHeadsOn() {
    browsingOptions(webHeads)
    row("row-$WEB_HEAD_CLOSE_ON_OPEN").assertIsEnabled()
    composeRule.onAllNodesWithTag("group-note").assertCountEquals(0)
    row("row-$AGGRESSIVE_LOADING").assertIsEnabled().performClick()
    assertThat(writes.single().first).isEqualTo(AGGRESSIVE_LOADING)
  }

  // The Minimize behavior row in each browsing mode

  private val minimizeNormally: String get() = context.resources.getStringArray(R.array.minimizePreferenceKeys)[0]
  private val minimizeToWebHead: String get() = context.resources.getStringArray(R.array.minimizePreferenceKeys)[1]

  @Test
  fun minimizeIsGreyAndSaysItOpensABubbleInNativeBubbleMode() {
    browsingOptions(nativeBubbles.with(MINIMIZE_BEHAVIOR to minimizeToWebHead))
    row("row-$MINIMIZE_BEHAVIOR").assert(!hasText(string(R.string.minimize_to_web_head)))
    assertGreyRow(MINIMIZE_BEHAVIOR, string(R.string.minimize_always_opens_bubble))
  }

  @Test
  fun minimizeShowsTheChosenChoiceAndOpensItInSlideOverMode() {
    browsingOptions(slideOver.with(MINIMIZE_BEHAVIOR to minimizeNormally))
    row("row-$MINIMIZE_BEHAVIOR").assertIsEnabled()
      .assertTextContains(string(R.string.minimize_normally))
      .assert(!hasText(string(R.string.minimize_always_opens_bubble)))
      .performClick()
    composeRule.onNodeWithTag("list-dialog").assertIsDisplayed()
  }

  @Test
  fun minimizeShowsTheChosenChoiceInWebHeadsMode() {
    browsingOptions(webHeads.with(MINIMIZE_BEHAVIOR to minimizeToWebHead))
    row("row-$MINIMIZE_BEHAVIOR").assertIsEnabled()
      .assertTextContains(string(R.string.minimize_to_web_head))
      .assert(!hasText(string(R.string.minimize_always_opens_bubble)))
  }

  @Test
  fun theBottomBarSwitchFollowsTheStore() {
    browsingOptions(defaults.with(SettingsKeyTable.BOTTOM_BAR to true))
    row("row-${SettingsKeyTable.BOTTOM_BAR}").assertIsOn()
  }

  // Provider selection

  private val icon: Uri = Uri.parse("android.resource://com.android.chrome/0")
  private val providers = listOf(
    Provider("com.android.chrome", "Chrome", icon, installed = true),
    Provider("org.mozilla.firefox", "Firefox", icon, installed = false),
  )

  private fun providerScreen(state: ProviderSelectionUiState, log: MutableList<String>) = show {
    ProviderSelectionContent(
      state = state,
      onBack = {},
      onUseProvider = { log += "use:${it.packageName}" },
      onInstall = { log += "install:${it.packageName}" },
      onUseWebView = { log += "webview" },
      onGetChrome = { log += "chrome" },
      onRetry = { log += "retry" },
    )
  }

  @Test
  fun providersKeepTheOldOrderWithWebViewFirst() {
    val log = mutableListOf<String>()
    providerScreen(ProviderSelectionUiState.Success(providers, "com.android.chrome", usingWebView = false), log)
    composeRule.onNodeWithText(string(R.string.tab_providers)).assertExists()
    val webView = composeRule.onNodeWithTag("provider-webview").fetchSemanticsNode().boundsInRoot.top
    val chrome = composeRule.onNodeWithTag("provider-com.android.chrome").fetchSemanticsNode().boundsInRoot.top
    val firefox = composeRule.onNodeWithTag("provider-org.mozilla.firefox").fetchSemanticsNode().boundsInRoot.top
    assertThat(webView).isLessThan(chrome)
    assertThat(chrome).isLessThan(firefox)
    composeRule.onNodeWithTag("provider-com.android.chrome").assertIsSelected()
  }

  @Test
  fun aProviderOpensItsDetailsWithUseOrInstall() {
    val log = mutableListOf<String>()
    providerScreen(ProviderSelectionUiState.Success(providers, null, usingWebView = true), log)
    composeRule.onNodeWithTag("provider-com.android.chrome").performClick()
    composeRule.onNodeWithTag("provider-dialog").assertIsDisplayed()
    composeRule.onNodeWithText(string(R.string.use)).performClick()
    composeRule.onNodeWithTag("provider-org.mozilla.firefox").performClick()
    composeRule.onNodeWithTag("provider-confirm").performClick()
    assertThat(log).containsExactly("use:com.android.chrome", "install:org.mozilla.firefox").inOrder()
  }

  @Test
  fun webViewAsksFirst() {
    val log = mutableListOf<String>()
    providerScreen(ProviderSelectionUiState.Success(providers, "com.android.chrome", usingWebView = false), log)
    composeRule.onNodeWithTag("provider-webview").performClick()
    composeRule.onNodeWithText(string(R.string.webview_disadvantages)).assertExists()
    assertThat(log).isEmpty()
    composeRule.onNodeWithText(string(android.R.string.yes)).performClick()
    assertThat(log).containsExactly("webview")
  }

  @Test
  fun withNoProviderTheErrorOffersWebViewOrChrome() {
    val log = mutableListOf<String>()
    providerScreen(ProviderSelectionUiState.NoProvider(emptyList(), usingWebView = false), log)
    composeRule.onNodeWithTag("no-provider").assertIsDisplayed()
    composeRule.onNodeWithText(string(R.string.use_webview)).performClick()
    composeRule.onNodeWithText(string(R.string.get_chrome)).performClick()
    assertThat(log).containsExactly("webview", "chrome").inOrder()
  }
}
