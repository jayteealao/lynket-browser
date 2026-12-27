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

package arun.com.chromer.ui.navigation

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A link that is not a web address, in a short window at 200 % text with a very long address. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h320dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LinkErrorScreenTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val context = ApplicationProvider.getApplicationContext<Application>()

  private val address = "intent://" + "a-very-long-part-of-an-address/".repeat(66)

  private var backs = 0

  private fun show() {
    composeRule.setContent {
      val density = LocalDensity.current.density
      CompositionLocalProvider(LocalDensity provides Density(density, 2f)) {
        ChromerTheme(themeMode = ThemeMode.Light) { LinkErrorScreen(url = address, onBack = { backs++ }) }
      }
    }
  }

  @Test
  fun goBackCanBeReachedAndWorks() {
    assertThat(address.length).isAtLeast(2_000)
    show()
    val goBack = context.getString(R.string.go_back)
    composeRule.onNodeWithText(goBack).performScrollTo().assertIsDisplayed()
    val root = composeRule.onRoot().getBoundsInRoot()
    val button = composeRule.onNodeWithText(goBack).getBoundsInRoot()
    assertThat(button.bottom.value).isAtMost(root.bottom.value + 0.5f)
    assertThat(button.top.value).isAtLeast(root.top.value)
    composeRule.onNodeWithText(goBack).performClick()
    assertThat(backs).isEqualTo(1)
  }

  @Test
  fun theAddressShowsAtMostFourLines() {
    show()
    val layouts = mutableListOf<TextLayoutResult>()
    composeRule.onNodeWithText(address).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    val layout = layouts.single()
    assertThat(layout.lineCount).isAtMost(LINK_ERROR_ADDRESS_LINES)
    assertThat(layout.isLineEllipsized(layout.lineCount - 1)).isTrue()
  }
}
