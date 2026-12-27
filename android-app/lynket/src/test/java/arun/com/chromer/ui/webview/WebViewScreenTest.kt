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

package arun.com.chromer.ui.webview

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.browsing.menu.ActionButton
import arun.com.chromer.browsing.menu.BrowsingScreen
import arun.com.chromer.browsing.menu.HIDDEN_IN_A_BUBBLE
import arun.com.chromer.browsing.menu.browsingBottomBarItems
import arun.com.chromer.browsing.menu.browsingMenuItems
import arun.com.chromer.bubbles.BubblePageCount
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The web view's bars: title, address, progress, the actions, the bottom bar and hide on scroll. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class WebViewScreenTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val context = ApplicationProvider.getApplicationContext<Application>()
  private val text = { id: Int -> context.getString(id) }
  private val events = mutableListOf<String>()

  private fun show(
    page: WebViewPage,
    bottomBar: Boolean = true,
    bars: WebViewBarsState = WebViewBarsState(),
    fontScale: Float = 1f,
    inBubble: Boolean = false,
    notice: String? = null,
  ) {
    composeRule.setContent {
      val density = LocalDensity.current.density
      CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
        ChromerTheme {
          WebViewScreen(
            page = page,
            toolbarColour = Color(0xFF3F51B5),
            menuItems = browsingMenuItems(BrowsingScreen.WebView, bottomBar, ActionButton("Share", iconRes = R.drawable.ic_share_24dp), null, text, inBubble),
            bottomBarItems = browsingBottomBarItems(BrowsingScreen.WebView, bottomBar, text, inBubble),
            bars = bars,
            onClose = { events += "close" },
            onMenuItem = { events += context.resources.getResourceEntryName(it.id) },
            notice = notice,
            onDismissNotice = { events += "dismiss notice" },
          ) { modifier -> Box(modifier.background(Color.White).testTag("page")) }
        }
      }
    }
  }

  private val count get() = composeRule.onNodeWithTag("webview-count", useUnmergedTree = true)
  private val address get() = composeRule.onNodeWithTag("webview-address", useUnmergedTree = true)

  private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    return layouts.single()
  }

  @Test
  fun titleAddressAndProgressShow() {
    show(WebViewPage("Fixture", "http://localhost:8000/article.html", progress = 40))
    composeRule.onNodeWithText("Fixture").assertIsDisplayed()
    composeRule.onNodeWithText("http://localhost:8000/article.html").assertIsDisplayed()
    composeRule.onNodeWithTag("webview-progress").assertIsDisplayed()
    composeRule.onNodeWithTag("page").assertIsDisplayed()
  }

  @Test
  fun aLoadedPageHasNoProgressBar() {
    show(WebViewPage("Fixture", "http://localhost:8000/article.html", progress = 100))
    composeRule.onNodeWithTag("webview-progress").assertDoesNotExist()
  }

  @Test
  fun closeActionsAndTheFiveBottomBarActions() {
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100))
    composeRule.onNodeWithTag("webview-close").performClick()
    composeRule.onNodeWithTag("menu-menu_action_button").performClick()
    listOf("bottom_bar_open_in_new_tab", "bottom_bar_share", "bottom_bar_tabs", "bottom_bar_minimize_tab", "bottom_bar_article_view")
      .forEach { composeRule.onNodeWithTag("menu-$it").performClick() }
    assertThat(events).containsExactly(
      "close", "menu_action_button", "bottom_bar_open_in_new_tab", "bottom_bar_share", "bottom_bar_tabs",
      "bottom_bar_minimize_tab", "bottom_bar_article_view",
    ).inOrder()
  }

  @Test
  fun withTheBottomBarOffTabsAndArticleAreInTheOverflow() {
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100), bottomBar = false)
    composeRule.onNodeWithTag("browsing-bottom-bar").assertDoesNotExist()
    composeRule.onNodeWithTag("browsing-overflow").performClick()
    composeRule.onNodeWithTag("menu-tabs").assertIsDisplayed()
    composeRule.onNodeWithTag("menu-bottom_bar_article_view").performClick()
    assertThat(events).containsExactly("bottom_bar_article_view")
  }

  @Test
  fun inABubbleOpenInFullWindowIsTheFirstItemOfTheMenu() {
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100, BubblePageCount(2, 3)), inBubble = true)
    composeRule.onNodeWithTag("browsing-overflow").performClick()

    val full = composeRule.onNodeWithTag("menu-menu_open_in_full_window")
    full.assertIsDisplayed()
    val items = composeRule.onAllNodes(hasAnyAncestor(hasTestTag("browsing-overflow-menu")))
      .fetchSemanticsNodes()
      .filter { SemanticsProperties.TestTag in it.config && it.config[SemanticsProperties.TestTag].startsWith("menu-") }
    assertThat(items.size).isGreaterThan(1)
    val fullTop = full.fetchSemanticsNode().boundsInRoot.top
    items.filter { it.config[SemanticsProperties.TestTag] != "menu-menu_open_in_full_window" }
      .forEach { assertThat(fullTop).isLessThan(it.boundsInRoot.top) }

    full.performClick()
    assertThat(events).containsExactly("menu_open_in_full_window")
  }

  @Test
  fun outsideABubbleTheMenuHasNoOpenInFullWindow() {
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100))
    composeRule.onNodeWithTag("browsing-overflow").performClick()

    composeRule.onNodeWithTag("menu-menu_copy_link").assertIsDisplayed()
    assertThat(composeRule.onAllNodesWithTag("menu-menu_open_in_full_window").fetchSemanticsNodes()).isEmpty()
  }

  private fun menuTags(): List<String> =
    composeRule.onAllNodes(hasAnyAncestor(hasTestTag("browsing-overflow-menu")))
      .fetchSemanticsNodes()
      .filter { SemanticsProperties.TestTag in it.config && it.config[SemanticsProperties.TestTag].startsWith("menu-") }
      .map { it.config[SemanticsProperties.TestTag] }

  private fun barTags(): List<String> =
    composeRule.onAllNodes(hasAnyAncestor(hasTestTag("browsing-bottom-bar")))
      .fetchSemanticsNodes()
      .filter { SemanticsProperties.TestTag in it.config && it.config[SemanticsProperties.TestTag].startsWith("menu-") }
      .map { it.config[SemanticsProperties.TestTag] }

  private val hiddenTags get() = HIDDEN_IN_A_BUBBLE.map { "menu-" + context.resources.getResourceEntryName(it) }

  @Test
  fun inABubbleTheMenuAndTheBarShowNoHiddenItemAndEveryOtherOne() {
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100, BubblePageCount(2, 3)), inBubble = true)
    composeRule.onNodeWithTag("browsing-overflow").performClick()

    assertThat(menuTags()).containsNoneIn(hiddenTags)
    assertThat(menuTags()).containsExactly(
      "menu-menu_open_in_full_window", "menu-menu_copy_link", "menu-menu_open_with", "menu-menu_share",
      "menu-menu_add_to_home_screen",
    ).inOrder()
    assertThat(barTags()).containsNoneIn(hiddenTags)
    assertThat(barTags()).containsExactly(
      "menu-bottom_bar_open_in_new_tab", "menu-bottom_bar_share", "menu-bottom_bar_tabs", "menu-bottom_bar_article_view",
    ).inOrder()
    composeRule.onNodeWithTag("menu-menu_action_button").assertIsDisplayed()
  }

  @Test
  fun outsideABubbleTheMenuAndTheBarShowEveryItem() {
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100))
    composeRule.onNodeWithTag("browsing-overflow").performClick()

    assertThat(menuTags()).containsExactly(
      "menu-menu_copy_link", "menu-menu_open_with", "menu-menu_share", "menu-menu_history", "menu-menu_add_to_home_screen",
    ).inOrder()
    assertThat(barTags()).containsExactly(
      "menu-bottom_bar_open_in_new_tab", "menu-bottom_bar_share", "menu-bottom_bar_tabs", "menu-bottom_bar_minimize_tab",
      "menu-bottom_bar_article_view",
    ).inOrder()
  }

  // Real text measurement: the legacy graphics mode does not break lines. The font scale is the
  // device's, so the menu's own window takes it too.
  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun atDoubleTextSizeOpenInFullWindowStaysWhole() {
    RuntimeEnvironment.setFontScale(2f)
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100, BubblePageCount(2, 3)), inBubble = true)
    composeRule.onNodeWithTag("browsing-overflow").performClick()

    val label = composeRule.onNodeWithText("Open in full window", useUnmergedTree = true)
    label.assertIsDisplayed()
    val layout = label.textLayout()
    assertThat(layout.layoutInput.density.fontScale).isEqualTo(2f)
    assertThat(layout.didOverflowHeight).isFalse()
    assertThat(layout.getLineEnd(layout.lineCount - 1)).isEqualTo("Open in full window".length)
    val item = composeRule.onNodeWithTag("menu-menu_open_in_full_window").fetchSemanticsNode().boundsInRoot
    val text = label.fetchSemanticsNode().boundsInRoot
    assertThat(text.top).isAtLeast(item.top)
    assertThat(text.bottom).isAtMost(item.bottom)
    assertThat(text.right).isAtMost(item.right)
  }

  @Test
  fun theCountFollowsTheAddressAfterASeparator() {
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100, BubblePageCount(3, 7)))

    count.assertTextEquals("· 3 of 7")
    assertThat(count.fetchSemanticsNode().boundsInRoot.left).isAtLeast(address.fetchSemanticsNode().boundsInRoot.right)
  }

  @Test
  fun withNoAddressTheCountStandsAlone() {
    show(WebViewPage("Fixture", "", 40, BubblePageCount(3, 7)))

    count.assertTextEquals("3 of 7")
    address.assertDoesNotExist()
  }

  @Test
  fun withAnAddressThatRepeatsTheTitleTheCountStandsAlone() {
    show(WebViewPage("http://localhost:8000/a.html", "http://localhost:8000/a.html", 40, BubblePageCount(3, 7)))

    count.assertTextEquals("3 of 7")
    address.assertDoesNotExist()
  }

  @Test
  fun noCountDrawsNoCountAndLeavesTheAddress() {
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100))

    count.assertDoesNotExist()
    address.assertTextEquals("http://localhost:8000/a.html")
    composeRule.onNodeWithText("·", substring = true).assertDoesNotExist()
  }

  @Test
  fun theCountIsSpokenAsAPage() {
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100, BubblePageCount(3, 7)))

    count.assertContentDescriptionEquals("Page 3 of 7")
  }

  // Real text measurement: the legacy graphics mode does not break lines.
  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun atDoubleTextSizeALongAddressGivesWayAndTheCountStaysWhole() {
    val long = "https://subdomain.of.a.very.long.example.co.uk/2026/10/31/" + "a-very-long-path/".repeat(8)
    show(WebViewPage("Fixture", long, 100, BubblePageCount(12, 12)), fontScale = 2f)

    assertThat(count.textLayout().hasVisualOverflow).isFalse()
    assertThat(address.textLayout().hasVisualOverflow).isTrue()
    count.assertIsDisplayed()
  }

  @Test
  fun theCountHidesWithTheTopBar() {
    val bars = WebViewBarsState()
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100, BubblePageCount(3, 7)), bars = bars)
    composeRule.waitForIdle()
    count.assertIsDisplayed()

    composeRule.runOnIdle { bars.onPageScroll(2_000, 0) }
    composeRule.runOnIdle { assertThat(bars.top.collapsedFraction).isEqualTo(1f) }

    count.assertIsNotDisplayed()
  }

  @Test
  @Config(qualifiers = "fa")
  fun theNumbersTakeTheDigitsOfTheLocale() {
    show(WebViewPage("Fixture", "", 100, BubblePageCount(3, 7)))

    val text = count.fetchSemanticsNode().config[SemanticsProperties.Text].single().text
    assertThat(text).contains("۳")
    assertThat(text).contains("۷")
    assertThat(text.none { it in '0'..'9' }).isTrue()
    val spoken = count.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
    assertThat(spoken.none { it in '0'..'9' }).isTrue()
  }

  @Test
  fun barsHideWhileThePageScrollsDownAndReturnAtTheTop() {
    val bars = WebViewBarsState()
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100), bars = bars)
    composeRule.waitForIdle()
    composeRule.runOnIdle { bars.onPageScroll(2_000, 0) }
    composeRule.runOnIdle {
      assertThat(bars.top.collapsedFraction).isEqualTo(1f)
      assertThat(bars.bottom.fraction).isEqualTo(1f)
      bars.onPageScroll(1_900, 2_000)
      assertThat(bars.top.collapsedFraction).isLessThan(1f)
      bars.onPageScroll(0, 1_900)
      assertThat(bars.top.collapsedFraction).isWithin(0.001f).of(0f)
      assertThat(bars.bottom.fraction).isWithin(0.001f).of(0f)
    }
  }

  /**
   * The page keeps one size while the top bar collapses and returns: it moves with the bar and is
   * resized at most once each time the bar comes to rest, never on every scroll frame. When the bar
   * is back at rest, the page ends where it ended before, so its end stays in reach.
   */
  @Test
  fun thePageKeepsItsSizeWhileTheBarMoves() {
    val bars = WebViewBarsState()
    val heights = mutableListOf<Float>()
    val tops = mutableListOf<Float>()
    val bottoms = mutableListOf<Float>()
    composeRule.setContent {
      ChromerTheme {
        WebViewScreen(
          page = WebViewPage("Fixture", "http://localhost:8000/a.html", 100),
          toolbarColour = Color(0xFF3F51B5),
          menuItems = emptyList(),
          bottomBarItems = emptyList(),
          bars = bars,
          onClose = {},
          onMenuItem = {},
        ) { modifier ->
          Box(
            modifier.background(Color.White).testTag("page").onGloballyPositioned {
              val b = it.boundsInRoot()
              // The laid-out size: the bounds are clipped to the screen, and the page may reach past it.
              heights += it.size.height.toFloat()
              tops += b.top
              bottoms += b.bottom
            },
          )
        }
      }
    }
    composeRule.waitForIdle()
    val restingBottom = bottoms.last()
    var y = 0
    while (y < 400) {
      val old = y
      y += 8
      composeRule.runOnIdle { bars.onPageScroll(y, old) }
    }
    while (y > 0) {
      val old = y
      y -= 8
      composeRule.runOnIdle { bars.onPageScroll(y, old) }
    }
    composeRule.waitForIdle()

    // Resized only when the bar rests (collapsed, then back), not once per frame.
    assertThat(heights.distinct().size).isAtMost(3)
    // The page followed the bar while it moved.
    assertThat(tops.distinct().size).isAtLeast(5)
    assertThat(bottoms.last()).isWithin(0.5f).of(restingBottom)
  }

  /** A bar left part-way when the page stops comes to rest whole, so the page is resized once. */
  @Test
  fun aTopBarLeftPartWaySettlesWhole() {
    val bars = WebViewBarsState()
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100), bars = bars)
    composeRule.waitForIdle()
    composeRule.runOnIdle { bars.onPageScroll(40, 0) }
    composeRule.runOnIdle { assertThat(bars.top.collapsedFraction).isNotIn(listOf(0f, 1f)) }
    composeRule.mainClock.advanceTimeBy(1_000)
    // + 0f turns the -0.0 of a shown bar (0 / a negative limit) into 0.0.
    composeRule.runOnIdle { assertThat(bars.top.collapsedFraction + 0f).isAnyOf(0f, 1f) }
  }

  @Test
  fun aNoticeStaysUntilDismissed() {
    val notice = text(R.string.web_view_incognito_shared_cookies)
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100), notice = notice)

    composeRule.onNodeWithText(notice).assertIsDisplayed()
    composeRule.mainClock.advanceTimeBy(60_000)
    composeRule.onNodeWithText(notice).assertIsDisplayed()

    composeRule.onNodeWithText(text(R.string.web_view_notice_dismiss)).performClick()
    composeRule.waitForIdle()
    assertThat(events).containsExactly("dismiss notice")
    composeRule.onNodeWithText(notice).assertDoesNotExist()
  }

  /** The notice sits above the bottom bar, whether the bar is shown or has slid away. */
  @Test
  fun aNoticeDoesNotCoverTheBottomBar() {
    val notice = text(R.string.web_view_incognito_shared_cookies)
    val bars = WebViewBarsState()
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100), bars = bars, notice = notice)
    composeRule.waitForIdle()

    val noticeBottom = { composeRule.onNodeWithText(notice).fetchSemanticsNode().boundsInRoot.bottom }
    val barTop = { composeRule.onNodeWithTag("browsing-bottom-bar").fetchSemanticsNode().boundsInRoot.top }
    assertThat(noticeBottom()).isAtMost(barTop() + 0.5f)

    val shownAt = noticeBottom()
    composeRule.runOnIdle { bars.onPageScroll(2_000, 0) }
    composeRule.mainClock.advanceTimeBy(1_000)
    composeRule.waitForIdle()
    // The bar slid away below the screen: the notice follows it down, and stays on the screen.
    assertThat(noticeBottom()).isGreaterThan(shownAt)
    composeRule.onNodeWithText(notice).assertIsDisplayed()
  }

  /** While the top bar collapses, the page still reaches the end of the screen: no strip opens below it. */
  @Test
  fun thePageCoversTheScreenWhileTheTopBarCollapses() {
    val bars = WebViewBarsState()
    var pageBottom = 0f
    var rootHeight = 0f
    composeRule.setContent {
      ChromerTheme {
        WebViewScreen(
          page = WebViewPage("Fixture", "http://localhost:8000/a.html", 100),
          toolbarColour = Color(0xFF3F51B5),
          menuItems = emptyList(),
          bottomBarItems = emptyList(),
          bars = bars,
          onClose = {},
          onMenuItem = {},
          modifier = Modifier.onGloballyPositioned { rootHeight = it.boundsInRoot().height },
        ) { modifier ->
          Box(modifier.background(Color.White).onGloballyPositioned { pageBottom = it.boundsInRoot().bottom })
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.mainClock.autoAdvance = false
    composeRule.runOnIdle { bars.onPageScroll(40, 0) }
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.runOnIdle {
      assertThat(bars.top.collapsedFraction).isNotIn(listOf(0f, 1f))
      assertThat(pageBottom).isAtLeast(rootHeight - 0.5f)
    }
  }

  @Test
  fun noNoticeShowsWithoutOne() {
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100))

    composeRule.onNodeWithText(text(R.string.web_view_incognito_shared_cookies)).assertDoesNotExist()
  }

  /** Shows a page, scrolls it by [steps] (each the page's next scroll position, as a share of the bar's height), then lets it rest. */
  private fun settleAfter(vararg steps: Float): Float {
    val bars = WebViewBarsState()
    show(WebViewPage("Fixture", "http://localhost:8000/a.html", 100), bars = bars)
    composeRule.waitForIdle()
    var height = 0f
    composeRule.runOnIdle { height = -bars.top.heightOffsetLimit }
    var y = 0
    steps.forEach { share ->
      val next = (share * height).toInt()
      composeRule.runOnIdle { bars.onPageScroll(next, y) }
      y = next
    }
    composeRule.mainClock.advanceTimeBy(1_000)
    var fraction = -1f
    composeRule.runOnIdle { fraction = bars.top.collapsedFraction + 0f }
    return fraction
  }

  @Test
  fun aBarLeftAThirdCollapsedSettlesShown() {
    assertThat(settleAfter(1 / 3f)).isEqualTo(0f)
  }

  @Test
  fun aBarLeftMostlyCollapsedFarDownThePageSettlesHidden() {
    assertThat(settleAfter(3f, 2.6f)).isEqualTo(1f)
  }

  @Test
  fun aBarLeftMostlyCollapsedNearTheTopSettlesShown() {
    assertThat(settleAfter(0.8f)).isEqualTo(0f)
  }
}
