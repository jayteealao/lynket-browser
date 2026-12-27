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

package arun.com.chromer.tabs

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File

/**
 * The task state that the tabs manager reads is held by injected singletons ([IncognitoTasks],
 * [StartingTasks]), not by static state in an activity: a static outlives the app component, so one
 * test's tasks would reach the next, and the tabs layer would depend on a screen class.
 */
class TabStateInjectedSourceTest {

  private val main = File("src/main/java/arun/com/chromer")

  @Test
  fun theCustomTabActivityKeepsNoStaticTaskState() {
    val text = File(main, "browsing/customtabs/CustomTabActivity.kt").readText()

    assertWithMessage("a companion in the Custom Tab activity").that(text).doesNotContain("companion object")
    assertThat(text).contains("lateinit var startingTasks: StartingTasks")
  }

  @Test
  fun theTabsManagerDoesNotReachIntoAnActivityForTaskState() {
    val text = File(main, "tabs/DefaultTabsManager.kt").readText()

    assertWithMessage("a read of the Custom Tab activity's state").that(text).doesNotContain("CustomTabActivity.")
    assertThat(text).contains("startingTasks: StartingTasks")
  }
}
