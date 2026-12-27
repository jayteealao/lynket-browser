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

package arun.com.chromer.data.database

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import arun.com.chromer.data.database.dao.mergeHistoryRows
import arun.com.chromer.data.database.entity.WebsiteEntity
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** An empty detail of the newer row never wins a merge: the older row's detail is kept. */
@RunWith(RobolectricTestRunner::class)
class MergeHistoryRowsTest {

  private val url = "https://example.com/story"

  private val older = WebsiteEntity(
    url = url,
    title = "Old title",
    faviconUrl = "https://example.com/icon.png",
    canonicalUrl = "https://example.com/story/",
    themeColor = "#0B6E4F",
    ampUrl = "https://example.com/amp/story",
    createdAt = 1_000L,
  )

  private val emptyNewer = WebsiteEntity(
    url = url,
    title = "",
    faviconUrl = "",
    canonicalUrl = "",
    themeColor = "",
    ampUrl = "",
    createdAt = 2_000L,
  )

  private val context: Context = RuntimeEnvironment.getApplication()
  private val database = Room.inMemoryDatabaseBuilder<ChromerDatabase>(context)
    .setDriver(AndroidSQLiteDriver())
    .build()

  @After
  fun tearDown() = database.close()

  @Test
  fun emptyDetailsOfTheNewerRowKeepTheOlderOnesInBothOrders() {
    for (merged in listOf(mergeHistoryRows(older, emptyNewer), mergeHistoryRows(emptyNewer, older))) {
      assertThat(merged.title).isEqualTo("Old title")
      assertThat(merged.faviconUrl).isEqualTo(older.faviconUrl)
      assertThat(merged.canonicalUrl).isEqualTo(older.canonicalUrl)
      assertThat(merged.themeColor).isEqualTo(older.themeColor)
      assertThat(merged.ampUrl).isEqualTo(older.ampUrl)
      assertThat(merged.createdAt).isEqualTo(2_000L)
    }
  }

  @Test
  fun aNonEmptyDetailOfTheNewerRowStillWins() {
    val merged = mergeHistoryRows(older, emptyNewer.copy(title = "New title"))

    assertThat(merged.title).isEqualTo("New title")
  }

  @Test
  fun aMissingDetailOfTheNewerRowTakesTheOlderOne() {
    val merged = mergeHistoryRows(older, WebsiteEntity(url = url, createdAt = 2_000L))

    assertThat(merged.title).isEqualTo("Old title")
    assertThat(merged.ampUrl).isEqualTo(older.ampUrl)
  }

  @Test
  fun theImportKeepsTheOlderTitleWhenTheNewerRowHasNone() = runTest {
    val dao = database.websiteDao()
    dao.insert(older)

    dao.mergeLegacyRows(listOf(emptyNewer.copy(faviconUrl = null, canonicalUrl = null, themeColor = null)))

    val stored = dao.getByUrl(url)
    assertThat(stored?.title).isEqualTo("Old title")
    assertThat(stored?.ampUrl).isEqualTo(older.ampUrl)
  }
}
