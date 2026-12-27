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
import android.webkit.WebResourceRequest
import android.webkit.WebView
import arun.com.chromer.R
import arun.com.chromer.tabs.CATEGORY_INCOGNITO
import arun.com.chromer.tabs.markIncognito
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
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
import org.robolectric.shadows.ShadowToast

/**
 * Mail, phone and app links a page follows go to the app for them after a tap, never with a
 * component, selector, grant or Lynket's own mark; the page stays as it is. Without a tap nothing
 * opens. Files, content addresses and Lynket's own screens are never handed out.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class WebViewExternalLinkTest {
  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  private val application: Application get() = RuntimeEnvironment.getApplication()
  private val pageUrl = "https://example.com/links"

  @Before
  fun setUp() {
    hiltRule.inject()
  }

  private fun open(incognito: Boolean = false): WebViewActivity {
    val intent = Intent(application, WebViewActivity::class.java).setData(Uri.parse(pageUrl))
    if (incognito) intent.markIncognito()
    return Robolectric.buildActivity(WebViewActivity::class.java, intent).setup().get()
  }

  private fun WebViewActivity.ownWebView(): WebView =
    WebViewActivity::class.java.getDeclaredField("webView").apply { isAccessible = true }.get(this) as WebView

  private fun request(url: String, gesture: Boolean = true, mainFrame: Boolean = true) = object : WebResourceRequest {
    override fun getUrl(): Uri = Uri.parse(url)
    override fun isForMainFrame() = mainFrame
    override fun isRedirect() = false
    override fun hasGesture() = gesture
    override fun getMethod() = "GET"
    override fun getRequestHeaders(): Map<String, String> = emptyMap()
  }

  /** Follows [url] as the page would; returns whether the web view kept the WebView from it. */
  private fun WebViewActivity.follow(url: String, gesture: Boolean = true, mainFrame: Boolean = true): Boolean {
    val view = ownWebView()
    return shadowOf(view).webViewClient.shouldOverrideUrlLoading(view, request(url, gesture, mainFrame))
  }

  private fun WebViewActivity.started(): Intent? = shadowOf(this).nextStartedActivity

  @Test
  fun mailAndPhoneLinksOpenTheirAppAfterATap() {
    listOf("mailto:a@example.org", "tel:5551234").forEach { link ->
      val activity = open()

      assertWithMessage("$link kept from the WebView").that(activity.follow(link)).isTrue()
      val started = activity.started()!!
      assertThat(started.action).isEqualTo(Intent.ACTION_VIEW)
      assertThat(started.dataString).isEqualTo(link)
      assertThat(started.categories).contains(Intent.CATEGORY_BROWSABLE)
      assertThat(activity.getCurrentUrl()).isEqualTo(pageUrl)
      assertThat(shadowOf(activity.ownWebView()).lastLoadedUrl).isEqualTo(pageUrl)
    }
  }

  @Test
  fun anAppLinkLosesItsComponentSelectorGrantsAndLynketExtras() {
    val activity = open()
    // A selector and a package cannot both be set on one intent: this one has the selector.
    val evil = Intent("android.intent.action.VIEW", Uri.parse("zxing://scan/")).apply {
      component = android.content.ComponentName("com.example", "com.example.Evil")
      selector = Intent(Intent.ACTION_MAIN).setPackage("com.example")
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
      putExtra("browser_fallback_url", "https://example.org/")
      putExtra("arun.com.chromer.extra.SECRET", true)
      markIncognito()
    }

    assertThat(activity.follow(evil.toUri(Intent.URI_INTENT_SCHEME))).isTrue()
    val started = activity.started()!!
    assertThat(started.component).isNull()
    assertThat(started.selector).isNull()
    assertThat(started.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION).isEqualTo(0)
    assertThat(started.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION).isEqualTo(0)
    assertThat(started.categories).contains(Intent.CATEGORY_BROWSABLE)
    assertThat(started.categories).doesNotContain(CATEGORY_INCOGNITO)
    assertThat(started.hasExtra("arun.com.chromer.extra.SECRET")).isFalse()
    assertThat(started.hasExtra("EXTRA_KEY_INCOGNITO")).isFalse()
  }

  @Test
  fun anAppLinkKeepsNoLaunchFlagsOfThePage() {
    val activity = open()
    val link = Intent("android.intent.action.VIEW", Uri.parse("zxing://scan/")).apply {
      setPackage("com.example")
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)
    }.toUri(Intent.URI_INTENT_SCHEME)
    assertThat(link).contains("launchFlags=")

    assertThat(activity.follow(link)).isTrue()

    assertThat(activity.started()!!.flags).isEqualTo(0)
  }

  @Test
  fun anAppLinkNoAppTakesLoadsItsWebFallbackInThePage() {
    val activity = open()
    shadowOf(application).checkActivities(true)
    val link = "intent://scan/#Intent;scheme=zxing;package=com.example;S.browser_fallback_url=https%3A%2F%2Fexample.org%2Ffallback;end"

    assertThat(activity.follow(link)).isTrue()

    assertThat(shadowOf(activity.ownWebView()).lastLoadedUrl).isEqualTo("https://example.org/fallback")
  }

  @Test
  fun aLinkNoAppTakesShowsTheMessageAndThePageStays() {
    val activity = open()
    shadowOf(application).checkActivities(true)

    assertThat(activity.follow("foo:bar")).isTrue()

    assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo(application.getString(R.string.web_view_no_app_for_link))
    assertThat(shadowOf(activity.ownWebView()).lastLoadedUrl).isEqualTo(pageUrl)
    assertThat(activity.getCurrentUrl()).isEqualTo(pageUrl)
  }

  @Test
  fun withoutATapNothingOpens() {
    listOf("mailto:a@example.org", "tel:5551234", "intent://scan/#Intent;scheme=zxing;package=com.example;end").forEach { link ->
      val activity = open()

      assertWithMessage("$link kept from the WebView").that(activity.follow(link, gesture = false)).isTrue()
      assertWithMessage("$link started").that(activity.started()).isNull()
      assertWithMessage("$link in a frame").that(activity.follow(link, mainFrame = false)).isTrue()
      assertWithMessage("$link started from a frame").that(activity.started()).isNull()
    }
  }

  @Test
  fun filesContentAndLynketItselfAreNeverHandedOut() {
    listOf(
      "file:///sdcard/a.html",
      "content://media/external/1",
      "intent://x/#Intent;scheme=file;end",
      "intent:#Intent;component=arun.com.chromer.debug/arun.com.chromer.MainActivity;end",
      "intent:#Intent;package=arun.com.chromer;end",
      "intent:%zz#Intent;end;broken",
    ).forEach { link ->
      val activity = open()

      assertWithMessage("$link kept from the WebView").that(activity.follow(link)).isTrue()
      assertWithMessage("$link started").that(activity.started()).isNull()
      assertWithMessage("$link message").that(ShadowToast.getTextOfLatestToast())
        .isEqualTo(application.getString(R.string.web_view_no_app_for_link))
      ShadowToast.reset()
    }
  }

  @Test
  fun aWebAppLinkLoadsInTheSameIncognitoPage() {
    val activity = open(incognito = true)

    assertThat(activity.follow("intent://example.org/private#Intent;scheme=https;end")).isTrue()

    assertThat(activity.started()).isNull()
    assertThat(shadowOf(activity.ownWebView()).lastLoadedUrl).isEqualTo("https://example.org/private")
    assertThat(activity.incognito).isTrue()
  }

  @Test
  fun aWebLinkIsLoadedByTheWebView() {
    val activity = open()

    assertThat(activity.follow("https://example.org/next")).isFalse()
    assertThat(activity.started()).isNull()
  }

  @Test
  @Config(sdk = [24])
  fun onAndroidSevenAMailLinkOpensItsApp() {
    val activity = open()

    assertThat(activity.follow("mailto:a@example.org")).isTrue()

    assertThat(activity.started()?.dataString).isEqualTo("mailto:a@example.org")
  }

  @Test
  fun brokenAppLinksAreRefusedWithoutACrash() {
    val broken = listOf("i", "l", "f", "d", "b", "B", "c", "s").map { type -> "intent:#Intent;$type.x=not%20a%20value;end" } +
      listOf("intent:#Intent;S.x;end", "intent:#Intent;component=;end", "intent:#Intent;SEL;end;end", "intent://%#Intent;end")
    broken.forEach { link ->
      val activity = open()

      assertWithMessage("$link in a frame").that(activity.follow(link, mainFrame = false)).isTrue()
      assertWithMessage("$link without a tap").that(activity.follow(link, gesture = false)).isTrue()
      assertWithMessage("$link tapped").that(activity.follow(link)).isTrue()
      val started = activity.started()
      // A link that parses after all is handed out only stripped.
      if (started != null) assertWithMessage("$link component").that(started.component).isNull()
    }
  }

  @Test
  fun aWebAppLinkWithOnlyAComponentStaysInTheIncognitoPage() {
    val activity = open(incognito = true)

    assertThat(activity.follow("intent://example.org/c#Intent;scheme=https;component=com.example/.Browser;end")).isTrue()

    assertThat(activity.started()).isNull()
    assertThat(shadowOf(activity.ownWebView()).lastLoadedUrl).isEqualTo("https://example.org/c")
  }
}
