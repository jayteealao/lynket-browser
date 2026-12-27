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

package arun.com.chromer.ui.browsing

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.browsing.menu.BrowsingMenuItem
import arun.com.chromer.browsing.menu.BrowsingScreen
import arun.com.chromer.browsing.menu.browsingBottomBarItems
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The labels of the reader's and the web view's bottom bars on a 360 dp phone. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrowsingBottomBarTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val context = ApplicationProvider.getApplicationContext<Application>()

  private fun show(screen: BrowsingScreen, fontScale: Float): List<BrowsingMenuItem> {
    val items = browsingBottomBarItems(screen, true, context::getString)
    composeRule.setContent {
      val density = LocalDensity.current.density
      CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
        ChromerTheme(themeMode = ThemeMode.Light) {
          BrowsingBottomBar(items, MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurfaceVariant, onItem = {})
        }
      }
    }
    return items
  }

  private fun labelLayout(item: BrowsingMenuItem): TextLayoutResult {
    val tag = "menu-" + context.resources.getResourceEntryName(item.id) + "-label"
    val layouts = mutableListOf<TextLayoutResult>()
    composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    return layouts.single()
  }

  /** Every label is whole: no ellipsis, every line inside its action's width, and no line ends inside a word. */
  private fun assertReadable(items: List<BrowsingMenuItem>) {
    items.forEach { item ->
      val layout = labelLayout(item)
      val text = item.title
      assertWithMessage("${item.title} lines").that(layout.lineCount).isAtMost(2)
      repeat(layout.lineCount) { line ->
        assertWithMessage("${item.title} line $line ellipsized").that(layout.isLineEllipsized(line)).isFalse()
      }
      // Every line fits the width of its action, and no line is cut off at the bottom.
      val room = layout.layoutInput.constraints.maxWidth
      repeat(layout.lineCount) { line ->
        val width = layout.getLineRight(line) - layout.getLineLeft(line)
        assertWithMessage("${item.title} line $line is $width px wide in $room px").that(width).isAtMost(room + 0.5f)
      }
      assertWithMessage("${item.title} is cut off at the bottom").that(layout.didOverflowHeight).isFalse()
      for (line in 0 until layout.lineCount - 1) {
        val end = layout.getLineEnd(line)
        val breaksAtSpace = text[end - 1].isWhitespace() || text.getOrNull(end)?.isWhitespace() == true
        assertWithMessage("${item.title} breaks inside a word after line $line").that(breaksAtSpace).isTrue()
      }
    }
    val bar = composeRule.onNodeWithTag("browsing-bottom-bar").getBoundsInRoot()
    assertThat((bar.bottom - bar.top).value).isAtLeast(56f)
  }

  @Test
  fun readerLabelsCanBeReadAtLargeText() = assertReadable(show(BrowsingScreen.Article, 2f))

  @Test
  fun webViewLabelsCanBeReadAtLargeText() {
    val items = show(BrowsingScreen.WebView, 2f)
    assertReadable(items)
    // The share of the asked-for size the labels keep, for the record of this choice.
    val size = labelLayout(items.first()).layoutInput.style.fontSize.value
    println("Bottom bar labels at 200 % on 360 dp with five items: ${size} sp, drawn at ${size * 2f / 11f}x the default 11 sp label (2x asked)")
  }

  /** At the default text size the labels keep their single line, so the bar looks as before. */
  @Test
  fun atTheDefaultTextSizeEveryWebViewLabelStaysOnOneLine() {
    val items = show(BrowsingScreen.WebView, 1f)
    assertReadable(items)
    items.forEach { item -> assertWithMessage(item.title).that(labelLayout(item).lineCount).isEqualTo(1) }
    val bar = composeRule.onNodeWithTag("browsing-bottom-bar").getBoundsInRoot()
    assertThat((bar.bottom - bar.top).value).isWithin(0.5f).of(56f)
  }
}
