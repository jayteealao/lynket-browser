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

import android.Manifest
import android.app.Application
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import arun.com.chromer.R
import arun.com.chromer.tabs.markIncognito
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowContextImpl
import org.robolectric.shadows.ShadowToast

/**
 * A file a page offers goes to Downloads through the system's downloads, with a message; a `blob:`
 * or `data:` link, which only the page can read, says that it is not supported. Android 7 to 9 ask
 * for storage access first.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class WebViewDownloadTest {
  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  @Inject
  lateinit var hostCheck: FakeDownloadHostCheck

  private val application: Application get() = RuntimeEnvironment.getApplication()
  private val downloads get() = shadowOf(application.getSystemService(DownloadManager::class.java))

  @Before
  fun setUp() {
    hiltRule.inject()
  }

  private fun open(incognito: Boolean = false): WebViewActivity {
    val intent = Intent(application, WebViewActivity::class.java).setData(Uri.parse("https://example.com/files"))
    if (incognito) intent.markIncognito()
    return Robolectric.buildActivity(WebViewActivity::class.java, intent).setup().get()
  }

  private fun WebViewActivity.ownWebView(): WebView =
    WebViewActivity::class.java.getDeclaredField("webView").apply { isAccessible = true }.get(this) as WebView

  private fun WebViewActivity.download(url: String, disposition: String = "", mime: String = "") {
    val listener = shadowOf(ownWebView()).downloadListener
    assertWithMessage("download listener").that(listener).isNotNull()
    listener!!.onDownloadStart(url, "TestAgent", disposition, mime, 10)
  }

  /** The requests the system's downloads got, after the enqueue off the main thread. */
  private fun requests(expected: Int = 1): List<DownloadManager.Request> {
    for (i in 0 until 200) {
      shadowOf(Looper.getMainLooper()).idle()
      if (downloads.requestCount >= expected) break
      Thread.sleep(10)
    }
    shadowOf(Looper.getMainLooper()).idle()
    return (0L..20L).mapNotNull { downloads.getRequest(it) }
  }

  /** The latest message, once the download off the main thread has answered. */
  private fun awaitToast(): String? {
    for (i in 0 until 200) {
      shadowOf(Looper.getMainLooper()).idle()
      ShadowToast.getTextOfLatestToast()?.let { return it }
      Thread.sleep(10)
    }
    return null
  }

  @Test
  fun aFileGoesToDownloadsWithAMessage() {
    val activity = open()

    activity.download("https://example.org/a.pdf", "attachment; filename=\"a.pdf\"", "application/pdf")

    val request = shadowOf(requests().single())
    assertThat(request.uri.toString()).isEqualTo("https://example.org/a.pdf")
    assertThat(request.mimeType.toString()).isEqualTo("application/pdf")
    assertThat(request.destination.toString()).endsWith("a.pdf")
    assertThat(request.destination.toString()).contains("Download")
    assertThat(request.requestHeaders.map { it.first to it.second }).contains("User-Agent" to "TestAgent")
    assertThat(awaitToast()).isEqualTo(application.getString(R.string.web_view_download_started, "a.pdf"))
  }

  @Test
  fun aPageThatClosesAtOnceStillDownloads() {
    val controller = Robolectric.buildActivity(
      WebViewActivity::class.java,
      Intent(application, WebViewActivity::class.java).setData(Uri.parse("https://example.com/files")),
    ).setup()

    controller.get().download("https://example.org/e.pdf", "attachment; filename=\"e.pdf\"", "application/pdf")
    controller.pause().stop().destroy()

    assertThat(requests()).hasSize(1)
  }

  @Test
  fun aDownloadTheSystemRefusesSaysItFailed() {
    val activity = open()
    val manager = downloads
    Shadow.extract<ShadowContextImpl>(application.baseContext).setSystemService(Context.DOWNLOAD_SERVICE, null)

    activity.download("https://example.org/f.pdf", "attachment; filename=\"f.pdf\"", "application/pdf")

    assertThat(awaitToast()).isEqualTo(application.getString(R.string.web_view_download_failed))
    assertThat(manager.requestCount).isEqualTo(0)
  }

  @Test
  fun aNormalDownloadSendsTheSiteCookieAndAnIncognitoOneDoesNot() {
    CookieManager.getInstance().setCookie("https://example.org/b.txt", "session=kept")
    open().download("https://example.org/b.txt", "attachment; filename=\"b.txt\"", "text/plain")
    val normal = shadowOf(requests().single())
    assertThat(normal.requestHeaders.map { it.first to it.second }).contains("Cookie" to "session=kept")

    open(incognito = true).download("https://example.org/b.txt", "attachment; filename=\"b.txt\"", "text/plain")
    val incognito = shadowOf(requests(expected = 2).last())
    assertThat(incognito.requestHeaders.map { it.first }).doesNotContain("Cookie")
  }

  @Test
  fun aCookieIsNotSentWhenTheRequestCouldLeaveItsHost() {
    CookieManager.getInstance().setCookie("https://example.org/r.txt", "session=kept")
    hostCheck.stays = false

    open().download("https://example.org/r.txt", "attachment; filename=\"r.txt\"", "text/plain")

    val request = shadowOf(requests().single())
    assertThat(request.requestHeaders.map { it.first }).doesNotContain("Cookie")
    assertThat(hostCheck.asked).containsExactly("https://example.org/r.txt")
  }

  @Test
  fun aDownloadWithNoCookieNeverAsksTheHostCheck() {
    open().download("https://example.net/plain.txt", "attachment; filename=\"plain.txt\"", "text/plain")

    requests().single()
    assertThat(hostCheck.asked).isEmpty()
  }

  @Test
  fun blobAndDataLinksSayNotSupported() {
    listOf("blob:https://example.org/1", "data:text/plain,x").forEach { link ->
      val activity = open()
      activity.download(link)
      shadowOf(Looper.getMainLooper()).idle()

      assertWithMessage(link).that(downloads.requestCount).isEqualTo(0)
      assertWithMessage(link).that(ShadowToast.getTextOfLatestToast())
        .isEqualTo(application.getString(R.string.web_view_download_not_supported))
    }
  }

  @Test
  @Config(sdk = [28])
  fun androidNineAsksForStorageAndDownloadsAfterAGrant() {
    val activity = open()

    activity.download("https://example.org/c.zip", "attachment; filename=\"c.zip\"", "application/zip")
    shadowOf(Looper.getMainLooper()).idle()
    assertThat(downloads.requestCount).isEqualTo(0)
    val asked = shadowOf(activity).lastRequestedPermission
    assertThat(asked.requestedPermissions).asList().contains(Manifest.permission.WRITE_EXTERNAL_STORAGE)

    shadowOf(application).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(PackageManager.PERMISSION_GRANTED))

    assertThat(requests()).hasSize(1)
    assertThat(awaitToast()).isEqualTo(application.getString(R.string.web_view_download_started, "c.zip"))
  }

  @Test
  @Config(sdk = [28])
  fun twoDownloadsDuringOnePromptAskOnceAndBothStartAfterTheGrant() {
    val activity = open()

    activity.download("https://example.org/g.zip", "attachment; filename=\"g.zip\"", "application/zip")
    val asked = shadowOf(activity).lastRequestedPermission
    activity.download("https://example.org/h.zip", "attachment; filename=\"h.zip\"", "application/zip")
    shadowOf(Looper.getMainLooper()).idle()
    // No second prompt: the request on record is still the first one.
    assertThat(shadowOf(activity).lastRequestedPermission).isSameInstanceAs(asked)

    shadowOf(application).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(PackageManager.PERMISSION_GRANTED))

    assertThat(requests(expected = 2).map { shadowOf(it).uri.toString() })
      .containsExactly("https://example.org/g.zip", "https://example.org/h.zip")
  }

  @Test
  @Config(sdk = [28])
  fun androidNineRefusedStorageDownloadsNothingAndSaysWhy() {
    val activity = open()

    activity.download("https://example.org/d.zip", "attachment; filename=\"d.zip\"", "application/zip")
    shadowOf(Looper.getMainLooper()).idle()
    val asked = shadowOf(activity).lastRequestedPermission
    activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
    shadowOf(Looper.getMainLooper()).idle()

    assertThat(downloads.requestCount).isEqualTo(0)
    assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo(application.getString(R.string.web_view_download_needs_storage))
  }
}
