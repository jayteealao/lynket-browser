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

package arun.com.chromer.browsing.webview

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Once a newer page starts, the menu and Article mode act on it, also while its details load: the
 * page's website names the page on screen, not the earlier one. (The view model drops an earlier
 * page's late details; `BrowsingViewModelTest` covers that.)
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class WebViewStaleDetailsTest {
  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  private val application: Application get() = RuntimeEnvironment.getApplication()

  @Before
  fun setUp() {
    hiltRule.inject()
  }

  private fun WebViewActivity.ownWebView(): WebView =
    WebViewActivity::class.java.getDeclaredField("webView").apply { isAccessible = true }.get(this) as WebView

  @Test
  fun aNewerPageIsThePageTheMenuActsOn() {
    val a = "https://example.com/a"
    val b = "https://example.com/b"
    val intent = Intent(application, WebViewActivity::class.java).setData(Uri.parse(a))
    val activity = Robolectric.buildActivity(WebViewActivity::class.java, intent).setup().get()
    assertThat(activity.website?.url).isEqualTo(a)

    val view = activity.ownWebView()
    shadowOf(view).webViewClient.onPageStarted(view, b, null)

    assertThat(activity.website?.url).isEqualTo(b)
  }
}
