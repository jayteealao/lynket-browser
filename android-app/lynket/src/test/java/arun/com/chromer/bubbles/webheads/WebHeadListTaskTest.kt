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

package arun.com.chromer.bubbles.webheads

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.browsing.article.ArticleActivity
import arun.com.chromer.browsing.customtabs.CustomTabActivity
import arun.com.chromer.browsing.customtabs.CustomTabs
import arun.com.chromer.browsing.webview.WebViewActivity
import arun.com.chromer.bubbles.webheads.ui.context.WebHeadContextActivity
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.data.website.model.Website
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSettings

/**
 * The web head list has a task of its own, so opening it never clears Lynket's open screens, and a
 * page opened from it goes to a task of its own too, never into the list's task.
 */
@HiltAndroidTest
class WebHeadListTaskTest : LynketRobolectricSuite() {

  /** Animations off: a loading head's endless ring would move the paused looper's clock. */
  @Before
  fun animationsOff() {
    Settings.Global.putFloat(application.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
  }

  /** The service of a case, ended after it so nothing of it resumes in the next case. */
  private val services = RunningWebHeadServices()

  @After
  fun endServices() = services.endAll()

  private fun idle() = shadowOf(Looper.getMainLooper()).idle()

  @Test
  fun the_list_has_a_task_affinity_of_its_own() {
    val info = application.packageManager.getActivityInfo(ComponentName(application, WebHeadContextActivity::class.java), 0)

    assertThat(info.taskAffinity).isNotEqualTo(application.packageName)
    assertThat(info.taskAffinity).isNotEqualTo(application.applicationInfo.taskAffinity)
  }

  @Test
  fun the_service_opens_the_list_as_a_new_cleared_task() {
    ShadowSettings.setCanDrawOverlays(true)
    val service = services.track(
      Robolectric.buildService(
        WebHeadService::class.java,
        Intent(application, WebHeadService::class.java).setData(Uri.parse(A)),
      ).create().startCommand(0, 1),
    ).get()
    idle()

    service.onHeadsLongPress()

    val list = nextStarted(WebHeadContextActivity::class.java.name)
    assertThat(list.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    assertThat(list.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK).isNotEqualTo(0)
  }

  /** Opens [A] from a list, with Merge tabs [merge], and returns the page's intent of [className]. */
  private fun openFromTheList(merge: Boolean, className: String): Intent {
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.mergeTabs(merge)
    val list = Robolectric.buildActivity(WebHeadContextActivity::class.java, Intent(application, WebHeadContextActivity::class.java))
      .create()
      .get()
    list.open(Website(A))
    return nextStarted(className)
  }

  @Test
  fun with_merge_tabs_off_a_custom_tab_from_the_list_gets_a_task_of_its_own() {
    preferences.useWebView(false)
    // A browser that opens Custom Tabs, so the page is not sent to the app's web view.
    mockkObject(CustomTabs.Companion)
    try {
      every { CustomTabs.getCustomTabSupportingPackages(any()) } returns listOf("com.android.chrome")
      every { CustomTabs.customTabPackage(any()) } returns "com.android.chrome"
      every { CustomTabs.customTabPackageAmong(any(), any()) } returns "com.android.chrome"
      val page = openFromTheList(merge = false, CustomTabActivity::class.java.name)

      assertThat(page.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    } finally {
      unmockkObject(CustomTabs.Companion)
    }
  }

  @Test
  fun with_merge_tabs_off_a_web_view_page_from_the_list_gets_a_task_of_its_own() {
    preferences.useWebView(true)
    val page = openFromTheList(merge = false, WebViewActivity::class.java.name)

    assertThat(page.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
  }

  @Test
  fun with_merge_tabs_off_an_article_from_the_list_gets_a_task_of_its_own() {
    preferences.articleMode(true)
    val page = openFromTheList(merge = false, ArticleActivity::class.java.name)

    assertThat(page.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
  }

  @Test
  fun with_merge_tabs_on_a_page_from_the_list_keeps_its_own_document() {
    preferences.useWebView(true)
    val page = openFromTheList(merge = true, WebViewActivity::class.java.name)

    assertThat(page.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT).isNotEqualTo(0)
    assertThat(page.flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK).isNotEqualTo(0)
    assertThat(page.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
  }

  /** The next activity of [className] started (a page opens from a background coroutine; bounded wait). */
  private fun nextStarted(className: String): Intent {
    val shadowApp = shadowOf(application)
    val deadline = System.currentTimeMillis() + 5_000
    while (System.currentTimeMillis() < deadline) {
      idle()
      generateSequence { shadowApp.nextStartedActivity }
        .firstOrNull { it.component?.className == className }
        ?.let { return it }
      Thread.sleep(10)
    }
    throw AssertionError("No $className started")
  }

  private companion object {
    const val A = "https://a.example"
  }
}
