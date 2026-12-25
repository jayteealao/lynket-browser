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

package arun.com.chromer.browsing

import android.app.Application
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * A screen without history is finished as soon as it stops, so it can never get a result back: no
 * such screen may start anything for a result or ask for a permission. New tab, whose microphone
 * waits for the speech recogniser, keeps its history and finishes in onStop itself.
 *
 * What this does not cover: the scan reads only the file of each activity. A launcher in a
 * composable that the activity shows from another file (as New tab's microphone was, in
 * NewTabDialog.kt) is not seen; a new result or permission call in such a file needs its screen
 * taken off this list by hand. The list itself is pinned, so a new screen without history fails
 * the first test and gets looked at.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class NoHistoryScreensTest {

  private val context = ApplicationProvider.getApplicationContext<Application>()

  private val noHistory: List<String>
    get() = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_ACTIVITIES)
      .activities.orEmpty()
      .filter { it.flags and ActivityInfo.FLAG_NO_HISTORY != 0 }
      .map { it.name }
      .sorted()

  @Test
  fun theScreensWithoutHistoryAreTheseFive() {
    assertThat(noHistory).containsExactly(
      "arun.com.chromer.browsing.amp.AmpResolverActivity",
      "arun.com.chromer.browsing.openwith.OpenIntentWithActivity",
      "arun.com.chromer.browsing.optionspopup.ChromerOptionsActivity",
      "arun.com.chromer.bubbles.webheads.ui.context.WebHeadContextActivity",
      "arun.com.chromer.shortcuts.HomeScreenShortcutCreatorActivity",
    )
  }

  @Test
  fun noScreenWithoutHistoryWaitsForAResult() {
    val waits = Regex("ForActivityResult|startActivityForResult|requestPermissions|RequestPermission")
    for (name in noHistory) {
      val file = File("src/main/java/" + name.replace('.', '/') + ".kt")
      assertThat(file.exists()).isTrue()
      assertThat(waits.containsMatchIn(file.readText())).isFalse()
    }
  }
}
