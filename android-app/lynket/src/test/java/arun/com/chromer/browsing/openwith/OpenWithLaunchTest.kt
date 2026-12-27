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

package arun.com.chromer.browsing.openwith

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import arun.com.chromer.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * "Open with" starts the picked app in its own task as it is: an earlier screen of that app stays
 * (no task clear). A pick that the app cannot take shows a message, and nothing crashes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class OpenWithLaunchTest {

  private val application: Application = RuntimeEnvironment.getApplication()
  private val page = "https://example.com/page"
  private val browser = ComponentName("com.example.browser", "com.example.browser.Main")

  @Test
  fun theIntentJoinsTheAppsTaskWithoutClearingIt() {
    val intent = openWithIntent(page, browser)

    assertThat(intent.action).isEqualTo(Intent.ACTION_VIEW)
    assertThat(intent.dataString).isEqualTo(page)
    assertThat(intent.component).isEqualTo(browser)
    assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    assertThat(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK).isEqualTo(0)
  }

  @Test
  fun anInstalledAppOpensThePage() {
    shadowOf(application.packageManager).addOrUpdateActivity(
      ActivityInfo().apply {
        packageName = browser.packageName
        name = browser.className
        applicationInfo = ApplicationInfo().apply { packageName = browser.packageName }
      }
    )
    shadowOf(application).checkActivities(true)
    val screen = Robolectric.buildActivity(Activity::class.java).setup().get()

    screen.openWith(page, browser)

    val started = shadowOf(screen).nextStartedActivity
    assertThat(started.component).isEqualTo(browser)
    assertThat(started.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK).isEqualTo(0)
    assertThat(screen.isFinishing).isTrue()
    assertThat(ShadowToast.getTextOfLatestToast()).isNull()
  }

  @Test
  fun anAppThatIsGoneShowsAMessageAndTheScreenCloses() {
    shadowOf(application).checkActivities(true)
    val screen = Robolectric.buildActivity(Activity::class.java).setup().get()

    screen.openWith(page, ComponentName("com.example.gone", "com.example.gone.Main"))

    assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo(application.getString(R.string.open_with_failed))
    assertThat(screen.isFinishing).isTrue()
  }
}
