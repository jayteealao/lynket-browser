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

import android.content.Context
import android.database.sqlite.SQLiteDiskIOException
import androidx.paging.testing.asSnapshot
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** A history that cannot be read is a load error of History, search and the recents, never an empty history. */
@RunWith(RobolectricTestRunner::class)
class HistoryReadErrorTest {

  private val context: Context = RuntimeEnvironment.getApplication()
  private val history = FailingHistory(context)
  private val repository = ModernHistoryRepository(history.database, Dispatchers.Unconfined, StoredPages {})

  @After
  fun tearDown() = history.close()

  @Test
  fun pagedHistoryThatCannotBeReadIsALoadError() = runTest {
    val read = runCatching { repository.getPagedHistory().asSnapshot() }

    assertThat(read.exceptionOrNull()).isInstanceOf(SQLiteDiskIOException::class.java)
  }

  @Test
  fun aSearchOfHistoryThatCannotBeReadIsALoadError() = runTest {
    val read = runCatching { repository.getPagedSearch("x").asSnapshot() }

    assertThat(read.exceptionOrNull()).isInstanceOf(SQLiteDiskIOException::class.java)
  }

  @Test
  fun recentsThatCannotBeReadFailInsteadOfBeingEmpty() = runTest {
    val read = runCatching { repository.getRecents().first() }

    assertThat(read.exceptionOrNull()).isInstanceOf(SQLiteDiskIOException::class.java)
  }

  @Test
  fun pagedHistoryIsReadOnceTheDatabaseOpens() = runTest {
    history.failing = false

    val rows = repository.getPagedHistory().asSnapshot()

    assertThat(rows.map { it.title }).containsExactly(FailingHistory.STORED_TITLE)
  }
}
