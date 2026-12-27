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

package arun.com.chromer.data.webarticle.stores

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import arun.com.chromer.data.webarticle.model.WebArticle
import arun.com.chromer.data.website.stores.seedOtherVersion
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Making the article store does no disk work; its cache opens at its first use, off the main thread. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WebArticleCacheStoreTest {

  private val app: Application = ApplicationProvider.getApplicationContext()
  private val folder = File(app.externalCacheDir ?: app.cacheDir, WebArticle::class.java.name)

  @Test
  fun making_the_store_writes_no_journal() {
    WebArticleCacheStore(app)

    assertThat(File(folder, "journal").exists()).isFalse()
  }

  @Test
  fun making_the_store_leaves_a_folder_of_another_version_alone() {
    val seeded = seedOtherVersion(folder)

    WebArticleCacheStore(app)

    assertThat(seeded.exists()).isTrue()
  }

  @Test
  fun a_saved_article_is_read_back_and_the_cache_is_opened_then() = runBlocking<Unit> {
    val store = WebArticleCacheStore(app)
    val url = "https://example.com/article"

    val read = withContext(Dispatchers.IO) {
      store.saveWebArticle(WebArticle().apply { this.url = url; title = "Example article" }, url)
      store.getWebArticle(url)
    }

    assertThat(read?.title).isEqualTo("Example article")
    assertThat(File(folder, "journal").exists()).isTrue()
  }
}
