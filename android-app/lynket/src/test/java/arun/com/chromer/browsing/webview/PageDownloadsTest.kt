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

import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Downloads that wait for storage access: one prompt for all, kept across a recreation without cookies. */
@RunWith(RobolectricTestRunner::class)
class PageDownloadsTest {
  private fun downloads() = PageDownloads(
    ApplicationProvider.getApplicationContext(),
    CoroutineScope(Dispatchers.Unconfined),
    FakeDownloadHostCheck(),
  )

  private fun download(url: String, cookies: String? = null) =
    PageDownload(url, "Agent", "attachment; filename=\"f\"", "application/zip", cookies)

  @Test
  fun onlyTheFirstWaitingDownloadOpensThePrompt() {
    val downloads = downloads()

    assertThat(downloads.hold(download("https://example.org/a.zip"))).isFalse()
    assertThat(downloads.hold(download("https://example.org/b.zip"))).isTrue()
    assertThat(downloads.takeHeld().map { it.url }).containsExactly("https://example.org/a.zip", "https://example.org/b.zip").inOrder()
    assertThat(downloads.takeHeld()).isEmpty()
    assertThat(downloads.hold(download("https://example.org/c.zip"))).isFalse()
  }

  @Test
  fun waitingDownloadsComeBackAfterARecreationWithoutTheirCookies() {
    val first = downloads()
    first.hold(download("https://example.org/a.zip", cookies = "session=secret"))
    val state = Bundle()
    first.saveTo(state)

    val second = downloads()
    second.restoreFrom(state)

    val restored = second.takeHeld().single()
    assertThat(restored.url).isEqualTo("https://example.org/a.zip")
    assertThat(restored.userAgent).isEqualTo("Agent")
    assertThat(restored.mimeType).isEqualTo("application/zip")
    assertThat(restored.cookies).isNull()
  }

  @Test
  fun nothingWaitingSavesNothing() {
    val state = Bundle()
    downloads().saveTo(state)

    assertThat(state.isEmpty).isTrue()
  }
}
