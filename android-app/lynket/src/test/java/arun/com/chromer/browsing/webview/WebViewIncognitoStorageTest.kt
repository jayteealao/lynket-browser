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
import android.os.Looper
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import arun.com.chromer.R
import arun.com.chromer.tabs.markIncognito
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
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
import javax.inject.Inject

/**
 * Normal pages get site storage. Incognito pages use their own profile where the WebView has one,
 * which is emptied after the last incognito page, a bubble's included; without one they get no
 * site storage and read no cache.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class WebViewIncognitoStorageTest {
  @get:Rule(order = 0)
  val hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1)
  val composeRule = createEmptyComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  @Inject
  lateinit var api: FakeWebProfileApi

  private val application: Application get() = RuntimeEnvironment.getApplication()
  private val name = IncognitoWebProfile.PROFILE_NAME

  @Before
  fun setUp() {
    hiltRule.inject()
  }

  private fun <T : WebViewActivity> open(cls: Class<T>, link: String, incognito: Boolean): ActivityController<T> {
    val intent = Intent(application, cls).setData(Uri.parse(link))
    if (incognito) intent.markIncognito()
    return Robolectric.buildActivity(cls, intent).setup()
  }

  private fun WebViewActivity.ownWebView(): WebView =
    WebViewActivity::class.java.getDeclaredField("webView").apply { isAccessible = true }.get(this) as WebView

  private fun idle() = shadowOf(Looper.getMainLooper()).idle()

  /** Waits for the page to load: an incognito page loads once its marker is on disk. */
  private fun WebView.awaitLoad(): String? {
    repeat(200) {
      idle()
      shadowOf(this).lastLoadedUrl?.let { return it }
      Thread.sleep(10)
    }
    return null
  }

  @Test
  fun aNormalPageHasSiteStorageAndMakesNoProfileCall() {
    api.supported = true
    val view = open(WebViewActivity::class.java, "https://example.com/normal", incognito = false).get().ownWebView()

    assertThat(view.settings.domStorageEnabled).isTrue()
    assertThat(view.settings.cacheMode).isNotEqualTo(WebSettings.LOAD_NO_CACHE)
    assertThat(api.calls).isEmpty()
  }

  @Test
  fun anIncognitoPageUsesItsProfileBeforeItLoadsAndHasSiteStorage() {
    api.supported = true
    val link = "https://example.com/private"
    val view = open(WebViewActivity::class.java, link, incognito = true).get().ownWebView()

    assertThat(view.awaitLoad()).isEqualTo(link)
    assertThat(api.calls).contains("use $name")
    assertThat(api.loadedBeforeProfile).containsExactly(false)
    assertThat(view.settings.domStorageEnabled).isTrue()
  }

  @Test
  fun closingTheIncognitoPageClearsItsProfileOnce() {
    api.supported = true
    val controller = open(WebViewActivity::class.java, "https://example.com/private", incognito = true)
    controller.get().ownWebView().awaitLoad()

    controller.pause().stop().destroy()
    idle()

    assertThat(api.calls.count { it == "clear $name" }).isEqualTo(1)
  }

  @Test
  fun aStoppedRendererOfTheOnlyIncognitoPageDoesNotClearTheSessionBeforeTheNewPage() {
    api.supported = true
    val controller = open(WebViewActivity::class.java, "https://example.com/private", incognito = true)
    val view = controller.get().ownWebView()
    view.awaitLoad()

    val gone = object : RenderProcessGoneDetail() {
      override fun didCrash() = false
      override fun rendererPriorityAtExit() = 0
    }
    shadowOf(view).webViewClient.onRenderProcessGone(view, gone)
    idle()

    assertThat(api.calls).doesNotContain("clear $name")
  }

  @Test
  fun theProfileIsClearedOnlyAfterTheTabAndTheBubbleClose() {
    api.supported = true
    val tab = open(WebViewActivity::class.java, "https://example.com/tab", incognito = true)
    tab.get().ownWebView().awaitLoad()
    val bubble = open(EmbeddableWebViewActivity::class.java, "https://example.com/bubble", incognito = true)
    bubble.get().ownWebView().awaitLoad()

    tab.pause().stop().destroy()
    idle()
    assertThat(api.calls).doesNotContain("clear $name")

    bubble.pause().stop().destroy()
    idle()
    assertThat(api.calls.count { it == "clear $name" }).isEqualTo(1)
  }

  @Test
  fun closingANormalPageClearsNothing() {
    api.supported = true
    val controller = open(WebViewActivity::class.java, "https://example.com/normal", incognito = false)

    controller.pause().stop().destroy()
    idle()

    assertThat(api.calls).isEmpty()
  }

  @Test
  fun withoutProfilesAnIncognitoPageHasNoSiteStorageOrCacheAndStillLoads() {
    val link = "https://example.com/private-old"
    val view = open(WebViewActivity::class.java, link, incognito = true).get().ownWebView()

    assertThat(view.settings.domStorageEnabled).isFalse()
    assertThat(view.settings.cacheMode).isEqualTo(WebSettings.LOAD_NO_CACHE)
    assertThat(api.calls).isEmpty()
    assertThat(shadowOf(view).lastLoadedUrl).isEqualTo(link)
  }

  private val notice get() = application.getString(R.string.web_view_incognito_shared_cookies)

  @Test
  fun withoutProfilesAnIncognitoPageSaysThatCookiesAreShared() {
    open(WebViewActivity::class.java, "https://example.com/private-old", incognito = true)

    composeRule.onNodeWithText(notice).assertExists()
  }

  @Test
  fun aNormalPageAndAnIncognitoPageWithItsProfileShowNoNotice() {
    open(WebViewActivity::class.java, "https://example.com/normal-old", incognito = false)
    composeRule.onNodeWithText(notice).assertDoesNotExist()
  }

  @Test
  fun anIncognitoPageWithItsProfileShowsNoNotice() {
    api.supported = true
    open(WebViewActivity::class.java, "https://example.com/private", incognito = true).get().ownWebView().awaitLoad()
    composeRule.onNodeWithText(notice).assertDoesNotExist()
  }

  @Test
  fun aDismissedNoticeStaysGoneWhenThePageIsBuiltAgain() {
    val controller = open(WebViewActivity::class.java, "https://example.com/private-old", incognito = true)
    composeRule.onNodeWithText(application.getString(R.string.web_view_notice_dismiss)).performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText(notice).assertDoesNotExist()

    controller.recreate()
    composeRule.waitForIdle()

    composeRule.onNodeWithText(notice).assertDoesNotExist()
  }

  @Test
  fun anIncognitoPageWhoseProfileFailsShowsTheFailedPageAndLoadsNothing() {
    api.supported = true
    api.useFails = true
    val activity = open(WebViewActivity::class.java, "https://example.com/private-broken", incognito = true).get()
    idle()

    assertThat(shadowOf(activity.ownWebView()).lastLoadedUrl).isNull()
    composeRule.onNodeWithTag("webview-error", useUnmergedTree = true).assertExists()
  }
}
