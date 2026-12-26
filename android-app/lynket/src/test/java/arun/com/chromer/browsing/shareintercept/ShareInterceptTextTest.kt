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

package arun.com.chromer.browsing.shareintercept

import android.content.Intent
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.R
import arun.com.chromer.search.provider.SearchProviders
import arun.com.chromer.shared.Privacy
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.tabs.TabsModule
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

/**
 * Shared and selected text: styled words are used, a web link inside the text opens, other
 * `word:text` is searched, and a link of another kind (mail, phone, a file) opens nothing.
 */
@HiltAndroidTest
@UninstallModules(TabsModule::class)
class ShareInterceptTextTest : LynketRobolectricSuite() {

  @BindValue
  val tabsManager: TabsManager = mockk(relaxed = true)

  private fun googleSearch(text: String) = SearchProviders.GOOGLE_SEARCH_PROVIDER.getSearchUrl(text)

  /** Starts the activity with [intent] and waits until it has finished. */
  private fun share(intent: Intent): ShareInterceptActivity {
    intent.setClass(application, ShareInterceptActivity::class.java)
    val activity = Robolectric.buildActivity(ShareInterceptActivity::class.java, intent).create().get()
    val deadline = System.currentTimeMillis() + 5_000
    while (!activity.isFinishing && System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(5)
    }
    shadowOf(Looper.getMainLooper()).idle()
    assertThat(activity.isFinishing).isTrue()
    return activity
  }

  private fun send(text: CharSequence) = share(
    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
  )

  private fun opened(url: String) {
    verify(exactly = 1) {
      tabsManager.openUrl(any(), match { it.url == url }, any(), any(), any(), any(), Privacy.Normal, any())
    }
  }

  private fun openedNothingAndSaidInvalid() {
    verify(exactly = 0) { tabsManager.openUrl(any(), any(), any(), any(), any(), any(), any(), any()) }
    assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo(application.getString(R.string.invalid_link))
  }

  @Test
  fun styledSelectedTextIsSearched() {
    val styled = SpannableString("kotlin flows").apply {
      setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    share(
      Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, styled)
    )

    opened(googleSearch("kotlin flows"))
  }

  @Test
  fun wordsWithAColonAreSearched() {
    send("note:hello")

    opened(googleSearch("note:hello"))
  }

  @Test
  fun aMailLinkOpensNothing() {
    send("mailto:bob@example.com")

    openedNothingAndSaidInvalid()
  }

  @Test
  fun aPhoneLinkOpensNothing() {
    send("tel:5551234")

    openedNothingAndSaidInvalid()
  }

  @Test
  fun aContentLinkOpensNothing() {
    send("content://x/y")

    openedNothingAndSaidInvalid()
  }

  @Test
  fun anAddressInsideAnotherSchemeOpensNothing() {
    send("ftp://a.com/x")
    openedNothingAndSaidInvalid()
  }

  @Test
  fun aMailLinkWithAPathOpensNothing() {
    send("mailto:bob@example.com/x")
    openedNothingAndSaidInvalid()
  }

  @Test
  fun anAppContentLinkWithAHostOpensNothing() {
    send("content://com.example.app/x")
    openedNothingAndSaidInvalid()
  }

  @Test
  fun aWebLinkInTextOpensWithoutTheEndDot() {
    send("read https://example.com/a.")

    opened("https://example.com/a")
  }

  @Test(timeout = 5_000)
  fun aLinkFollowedByManyDotsOpensAtOnce() {
    send("http://a.com/" + ".".repeat(40))

    opened("http://a.com/")
  }

  @Test
  fun nonWebLinksAreTold() {
    assertThat(SharedText.isNonWebLink("mailto:bob@example.com")).isTrue()
    assertThat(SharedText.isNonWebLink("tel:5551234")).isTrue()
    assertThat(SharedText.isNonWebLink("  content://x/y  ")).isTrue()
    assertThat(SharedText.isNonWebLink("ftp://a.com/x")).isTrue()
    assertThat(SharedText.isNonWebLink("intent:#Intent;end")).isTrue()
    assertThat(SharedText.isNonWebLink("JavaScript:alert(1)")).isTrue()
  }

  @Test
  fun plainTextAndWebLinksAreNotNonWebLinks() {
    assertThat(SharedText.isNonWebLink("note:hello")).isFalse()
    assertThat(SharedText.isNonWebLink("Reminder:buy milk")).isFalse()
    assertThat(SharedText.isNonWebLink("https://example.com/a")).isFalse()
    assertThat(SharedText.isNonWebLink("HTTP://example.com")).isFalse()
    assertThat(SharedText.isNonWebLink("kotlin flows")).isFalse()
    assertThat(SharedText.isNonWebLink("see mailto:bob@example.com")).isFalse()
  }
}
