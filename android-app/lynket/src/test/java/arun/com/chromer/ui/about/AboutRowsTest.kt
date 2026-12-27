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

package arun.com.chromer.ui.about

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.R
import arun.com.chromer.shared.Constants
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** About links nowhere dead: no Google+ row or link, and the credited names stay, without a link. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class AboutRowsTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  @Test
  fun noRowLinksToGooglePlus() {
    lateinit var sections: List<AboutSection>
    composeRule.setContent { ChromerTheme { sections = aboutSections() } }
    composeRule.waitForIdle()
    val rows = sections.flatMap { it.rows }
    assertThat(rows.mapNotNull { it.link }.filter { "plus.google.com" in it || "google.com/+" in it }).isEmpty()
    assertThat(rows.map { it.title }.filter { "Google+" in it }).isEmpty()
  }

  @Test
  fun creditedNamesStayWithoutALinkAndTheAuthorRowsStay() {
    composeRule.setContent { ChromerTheme { AboutContent(onBack = {}, onRow = {}) } }
    composeRule.waitForIdle()
    val list = composeRule.onNode(hasScrollToNodeAction())
    val activity = composeRule.activity
    for (title in listOf(Constants.ME, activity.getString(R.string.connect_linkedIn), activity.getString(R.string.fork_on_github))) {
      list.performScrollToNode(hasText(title))
      composeRule.onNodeWithText(title).assertExists()
    }
    for (name in listOf("Patryk Goworowski", "Max Patchs")) {
      list.performScrollToNode(hasText(name))
      composeRule.onNodeWithText(name).assert(hasClickAction().not())
    }
  }
}
