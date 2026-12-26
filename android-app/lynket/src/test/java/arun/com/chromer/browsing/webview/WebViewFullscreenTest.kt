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
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** Fullscreen video covers the window; Back, the page or closing the page leaves it, once. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class WebViewFullscreenTest {
  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  private val application: Application get() = RuntimeEnvironment.getApplication()

  @Before
  fun setUp() {
    hiltRule.inject()
  }

  private fun open(): ActivityController<WebViewActivity> {
    val intent = Intent(application, WebViewActivity::class.java).setData(Uri.parse("https://example.com/video"))
    return Robolectric.buildActivity(WebViewActivity::class.java, intent).setup()
  }

  private fun WebViewActivity.ownWebView(): WebView =
    WebViewActivity::class.java.getDeclaredField("webView").apply { isAccessible = true }.get(this) as WebView

  private class Hidden : WebChromeClient.CustomViewCallback {
    var count = 0
    override fun onCustomViewHidden() {
      count++
    }
  }

  private fun WebViewActivity.chrome() = shadowOf(ownWebView()).webChromeClient

  private fun WebViewActivity.decor() = window.decorView as ViewGroup

  @Test
  fun fullscreenCoversTheWindowAndBackLeavesItOnce() {
    val activity = open().get()
    val video = View(activity)
    val hidden = Hidden()

    activity.chrome().onShowCustomView(video, hidden)
    assertThat(video.parent).isEqualTo(activity.decor())
    assertThat(video.layoutParams.width).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)
    assertThat(video.layoutParams.height).isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT)

    activity.onBackPressedDispatcher.onBackPressed()

    assertThat(video.parent).isNull()
    assertThat(hidden.count).isEqualTo(1)
    assertThat(activity.isFinishing).isFalse()
  }

  @Test
  fun thePageLeavingFullscreenRemovesTheVideo() {
    val activity = open().get()
    val video = View(activity)
    val hidden = Hidden()
    activity.chrome().onShowCustomView(video, hidden)

    activity.chrome().onHideCustomView()

    assertThat(video.parent).isNull()
    assertThat(hidden.count).isEqualTo(1)
  }

  @Test
  fun aSecondFullscreenWhileOneShowsIsAnsweredAtOnce() {
    val activity = open().get()
    val first = Hidden()
    val second = Hidden()
    activity.chrome().onShowCustomView(View(activity), first)

    val other = View(activity)
    activity.chrome().onShowCustomView(other, second)

    assertThat(second.count).isEqualTo(1)
    assertThat(other.parent).isNull()
    assertThat(first.count).isEqualTo(0)
  }

  @Test
  fun closingThePageInFullscreenRemovesTheVideo() {
    val controller = open()
    val activity = controller.get()
    val video = View(activity)
    val hidden = Hidden()
    activity.chrome().onShowCustomView(video, hidden)

    controller.pause().stop().destroy()

    assertThat(video.parent).isNull()
    assertThat(hidden.count).isEqualTo(1)
  }
}
