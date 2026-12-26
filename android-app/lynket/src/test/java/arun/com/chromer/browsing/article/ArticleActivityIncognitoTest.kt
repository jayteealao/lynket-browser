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

package arun.com.chromer.browsing.article

import android.content.Intent
import android.net.Uri
import android.os.Looper
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.browsing.webview.WebViewActivity
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.tabs.isMarkedIncognito
import arun.com.chromer.tabs.markIncognito
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** What an incognito reader opens stays incognito; what a normal reader opens stays normal. */
@HiltAndroidTest
class ArticleActivityIncognitoTest : LynketRobolectricSuite() {

  private val page = "http://127.0.0.1/article.html"

  @Before
  fun reset() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.useWebView(true)
  }

  private fun reader(incognito: Boolean): ArticleActivity {
    val intent = Intent(application, ArticleActivity::class.java).setData(Uri.parse(page))
    if (incognito) intent.markIncognito()
    val activity = Robolectric.buildActivity(ArticleActivity::class.java, intent).setup().get()
    shadowOf(application).clearNextStartedActivities()
    return activity
  }

  /** Every activity start the test has read so far, in order. */
  private val seen = mutableListOf<Intent>()

  /** The next tab the reader started: a link may open from a background coroutine (bounded wait). */
  private fun nextTab(timeoutMs: Long = 5_000): Intent {
    val shadowApp = shadowOf(application)
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      generateSequence { shadowApp.nextStartedActivity }
        .onEach { seen += it }
        .firstOrNull { it.component?.className == WebViewActivity::class.java.name }
        ?.let { return it }
      Thread.sleep(10)
    }
    throw AssertionError("No tab started within $timeoutMs ms")
  }

  @Test
  fun openInBrowserFromAnIncognitoReaderOpensAnIncognitoTab() {
    reader(incognito = true).openInBrowser(page)

    assertThat(nextTab().isMarkedIncognito()).isTrue()
  }

  @Test
  fun aKeywordChipInAnIncognitoReaderSearchesInAnIncognitoTab() {
    reader(incognito = true).searchKeyword("kotlin")

    assertThat(nextTab().isMarkedIncognito()).isTrue()
  }

  @Test
  fun aWebLinkInTheTextOfAnIncognitoReaderOpensAnIncognitoTab() {
    reader(incognito = true).readerLinks.openUri("https://example.org/a")

    val tab = nextTab()
    assertThat(tab.dataString).isEqualTo("https://example.org/a")
    assertThat(tab.isMarkedIncognito()).isTrue()
    assertThat(viewsStarted()).isEmpty()
  }

  @Test
  fun aMailLinkInTheTextOfAnIncognitoReaderStillOpensTheMailApp() {
    reader(incognito = true).readerLinks.openUri("mailto:a@example.org")

    assertThat(viewsStarted().map { it.dataString }).containsExactly("mailto:a@example.org")
  }

  /** The plain views of an address that were started, as a link handed to another app is. */
  private fun viewsStarted(): List<Intent> {
    shadowOf(Looper.getMainLooper()).idle()
    val shadowApp = shadowOf(application)
    seen += generateSequence { shadowApp.nextStartedActivity }
    return seen.filter { it.action == Intent.ACTION_VIEW && it.component == null }
  }

  @Test
  fun aNormalReaderOpensNormalTabs() {
    reader(incognito = false).openInBrowser(page)
    assertThat(nextTab().isMarkedIncognito()).isFalse()

    reader(incognito = false).searchKeyword("kotlin")
    assertThat(nextTab().isMarkedIncognito()).isFalse()
  }
}
