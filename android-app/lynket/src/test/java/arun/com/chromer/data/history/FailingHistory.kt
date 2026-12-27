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
import arun.com.chromer.data.database.ChromerDatabase
import arun.com.chromer.data.database.HistoryDatabase
import arun.com.chromer.data.database.entity.WebsiteEntity
import arun.com.chromer.util.TestClock
import kotlinx.coroutines.runBlocking

/**
 * A history whose database cannot be opened (a disk I/O error, kept for the next try) while
 * [failing] is true, and opens with one stored row, [STORED_TITLE], once it is false.
 */
class FailingHistory(private val context: Context, storedAt: Long = 1_000L) {

  @Volatile var failing = true

  private val opened = mutableListOf<ChromerDatabase>()

  val database = HistoryDatabase(context, legacyImport = null, clock = TestClock()) {
    if (failing) throw SQLiteDiskIOException("disk I/O error")
    ChromerDatabase.create(context).also { synchronized(opened) { opened += it } }
  }

  init {
    val seed = ChromerDatabase.create(context)
    runBlocking {
      seed.websiteDao().insert(WebsiteEntity(url = STORED_URL, title = STORED_TITLE, createdAt = storedAt))
    }
    seed.close()
  }

  fun close() = synchronized(opened) { opened.forEach { it.close() } }

  companion object {
    const val STORED_URL = "https://example.com/kept"
    const val STORED_TITLE = "A page kept in history"
  }
}
