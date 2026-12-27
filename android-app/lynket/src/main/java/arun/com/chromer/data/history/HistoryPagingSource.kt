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

import androidx.paging.PagingSource
import androidx.paging.PagingState
import arun.com.chromer.data.database.entity.WebsiteEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * History in pages, from the database's own paging source, which [open] gives once the database
 * is open. A database that cannot be opened is a load error, so the screen shows its error with
 * Retry, and Retry opens it again. Invalidation passes both ways: a change of the table renews
 * this source, and a renewal of this source ends the database's.
 *
 * The pages use no jumps (`RoomHistoryStore.PAGING_CONFIG`), so jump support is not passed on.
 */
internal class HistoryPagingSource(
  private val open: suspend () -> PagingSource<Int, WebsiteEntity>,
) : PagingSource<Int, WebsiteEntity>() {

  private val mutex = Mutex()

  @Volatile
  private var inner: PagingSource<Int, WebsiteEntity>? = null

  init {
    registerInvalidatedCallback { inner?.invalidate() }
  }

  override suspend fun load(params: LoadParams<Int>): LoadResult<Int, WebsiteEntity> {
    val source = try {
      inner ?: mutex.withLock { inner ?: open().also(::adopt) }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Timber.e(e, "History could not be read")
      return LoadResult.Error(e)
    }
    return source.load(params)
  }

  private fun adopt(source: PagingSource<Int, WebsiteEntity>) {
    inner = source
    source.registerInvalidatedCallback { invalidate() }
    // Renewed while the database was being opened: the callback above found no source to end.
    if (invalid) source.invalidate()
  }

  override fun getRefreshKey(state: PagingState<Int, WebsiteEntity>): Int? = inner?.getRefreshKey(state)
}
