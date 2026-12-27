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

package arun.com.chromer.data.common

import android.os.Parcelable
import `in`.arunkumarsampath.diskcache.ParcelDiskCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException

/**
 * A disk cache that is opened at its first use, on the IO dispatcher, never when its store is
 * made: opening reads the journal and, after an update, deletes the old folder. A failed open is
 * tried again at the next use.
 */
internal class LazyDiskCache<T : Parcelable>(private val open: () -> ParcelDiskCache<T>) {

  private val mutex = Mutex()

  @Volatile
  private var cache: ParcelDiskCache<T>? = null

  /** The open cache, or null when it could not be opened; the failure is logged. */
  suspend fun get(): ParcelDiskCache<T>? =
    try {
      require()
    } catch (e: IOException) {
      Timber.e(e, "Disk cache could not be opened")
      null
    }

  /** The open cache; an open that fails throws, for a caller that must report it, such as a delete. */
  @Throws(IOException::class)
  suspend fun require(): ParcelDiskCache<T> =
    cache ?: withContext(Dispatchers.IO) {
      mutex.withLock { cache ?: open().also { cache = it } }
    }
}
