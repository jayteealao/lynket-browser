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

package arun.com.chromer.data.website.stores

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Constants.NO_COLOR
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Making the store does no disk work; the page cache opens at its first use, off the main thread. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WebsiteDiskStoreTest {

  private val app: Application = ApplicationProvider.getApplicationContext()
  private val folder = File(app.externalCacheDir ?: app.cacheDir, "WebSiteCache")

  @Test
  fun making_the_store_writes_no_journal() {
    WebsiteDiskStore(app)

    assertThat(File(folder, "journal").exists()).isFalse()
  }

  @Test
  fun making_the_store_leaves_a_folder_of_another_version_alone() {
    val seeded = seedOtherVersion(folder)

    WebsiteDiskStore(app)

    assertThat(seeded.exists()).isTrue()
  }

  @Test
  fun a_saved_page_is_read_back_and_the_cache_is_opened_then() = runBlocking<Unit> {
    val store = WebsiteDiskStore(app)
    val url = "https://example.com/page"

    val read = withContext(Dispatchers.IO) {
      store.saveWebsite(Website(url).apply { title = "Example page" })
      store.getWebsite(url).first()
    }

    assertThat(read?.title).isEqualTo("Example page")
    assertThat(File(folder, "journal").exists()).isTrue()
  }

  @Test
  fun a_site_colour_is_kept_for_the_first_link_after_a_start() = runBlocking<Unit> {
    WebsiteDiskStore(app).saveWebsiteColor("example.com", GREEN)

    val afterStart = WebsiteDiskStore(app)

    assertThat(afterStart.getWebsiteColor("https://example.com/first-link").color).isEqualTo(GREEN)
  }

  @Test
  fun a_cleared_site_colour_is_gone_after_a_start() = runBlocking<Unit> {
    val store = WebsiteDiskStore(app)
    store.saveWebsiteColor("example.com", GREEN)

    store.clearCache()

    assertThat(WebsiteDiskStore(app).getWebsiteColor("https://example.com/").color).isEqualTo(NO_COLOR)
  }

  @Test
  fun a_site_never_saved_has_no_colour() = runBlocking<Unit> {
    WebsiteDiskStore(app).saveWebsiteColor("example.com", GREEN)

    assertThat(WebsiteDiskStore(app).getWebsiteColor("https://example.org/").color).isEqualTo(NO_COLOR)
  }

  @Test
  fun no_colour_is_kept_for_an_empty_host() = runBlocking<Unit> {
    val store = WebsiteDiskStore(app)
    store.saveWebsiteColor("", GREEN)

    assertThat(WebsiteDiskStore(app).getWebsiteColor("about:blank").color).isEqualTo(NO_COLOR)
  }

  private companion object {
    val GREEN = 0xFF0B6E4F.toInt()
  }
}

/** A cache folder whose journal names another version, with one file that opening it would delete. */
internal fun seedOtherVersion(folder: File): File {
  folder.mkdirs()
  File(folder, "journal").writeText("libcore.io.DiskLruCache\n1\n-1\n1\n\n")
  return File(folder, "seeded").apply { writeText("kept") }
}
