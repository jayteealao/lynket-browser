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

package arun.com.chromer.data.history

import arun.com.chromer.data.StoreGuard
import android.app.Application
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import arun.com.chromer.data.database.ChromerDatabase
import arun.com.chromer.data.database.HistoryDatabase
import arun.com.chromer.data.database.entity.toEntity
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.webarticle.DefaultWebArticleRepository
import arun.com.chromer.data.webarticle.model.WebArticle
import arun.com.chromer.data.webarticle.stores.WebArticleCacheStore
import arun.com.chromer.data.website.DefaultWebsiteRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.data.website.stores.WebsiteDiskStore
import arun.com.chromer.util.TestClock
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Delete all history also empties the stored page details and articles, and both stores keep
 * working afterwards, on the real disk stores and an in-memory history database.
 */
@RunWith(RobolectricTestRunner::class)
class DeleteAllStoresTest {

  private val context: Application = RuntimeEnvironment.getApplication()
  private val database = Room.inMemoryDatabaseBuilder<ChromerDatabase>(context)
    .setDriver(AndroidSQLiteDriver())
    .build()
  private val pages = WebsiteDiskStore(context)
  private val articles = WebArticleCacheStore(context)
  private val repository = ModernHistoryRepository(
    historyDatabase = HistoryDatabase(context, legacyImport = null, clock = TestClock()) { database },
    ioDispatcher = UnconfinedTestDispatcher(),
    storedPages = CachedStoredPages(
      DefaultWebsiteRepository(pages, mockk(relaxed = true), mockk(relaxed = true), StoreGuard(mockk<UserPreferencesRepository>(relaxed = true)), Dispatchers.IO),
      DefaultWebArticleRepository(mockk(relaxed = true), articles, StoreGuard(mockk<UserPreferencesRepository>(relaxed = true))),
    ),
  )

  @After
  fun tearDown() = database.close()

  private fun page(url: String) = Website(url).apply { title = "Page $url" }

  private fun article(url: String) = WebArticle(url).apply { title = "Article $url" }

  @Test
  fun deleteAllEmptiesHistoryPagesAndArticlesAndBothStoresWorkAfterwards() = runTest {
    val first = "https://example.com/first"
    pages.saveWebsite(page(first))
    articles.saveWebArticle(article(first))
    database.websiteDao().insert(page(first).toEntity())
    assertThat(pages.getWebsite(first).first()?.title).isEqualTo("Page $first")
    assertThat(articles.getWebArticle(first)?.title).isEqualTo("Article $first")

    repository.deleteAll()

    assertThat(database.websiteDao().getCount()).isEqualTo(0)
    assertThat(pages.getWebsite(first).first()).isNull()
    assertThat(articles.getWebArticle(first)).isNull()

    val second = "https://example.com/second"
    pages.saveWebsite(page(second))
    articles.saveWebArticle(article(second))
    assertThat(pages.getWebsite(second).first()?.title).isEqualTo("Page $second")
    assertThat(articles.getWebArticle(second)?.title).isEqualTo("Article $second")
  }

  @Test
  fun deleteAllForgetsTheStoredSiteColours() = runTest {
    pages.saveWebsiteColor("example.com", 0xFF0B6E4F.toInt())

    repository.deleteAll()

    assertThat(pages.getWebsiteColor("https://example.com/").color).isEqualTo(arun.com.chromer.shared.Constants.NO_COLOR)
  }
}
