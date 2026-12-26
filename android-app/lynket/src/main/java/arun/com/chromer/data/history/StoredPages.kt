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

import arun.com.chromer.data.webarticle.WebArticleRepository
import arun.com.chromer.data.website.WebsiteRepository
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** The copies of visited pages kept apart from history: page details and articles. */
fun interface StoredPages {
  /** Deletes every stored page and article; a failure is logged, and the other store is still emptied. */
  suspend fun clear()
}

@Singleton
class CachedStoredPages @Inject constructor(
  private val websiteRepository: WebsiteRepository,
  private val webArticleRepository: WebArticleRepository,
) : StoredPages {

  override suspend fun clear() {
    clearing("Stored pages") { websiteRepository.clearCache() }
    clearing("Stored articles") { webArticleRepository.clearCache() }
  }

  private inline fun clearing(what: String, clear: () -> Unit) {
    try {
      clear()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Timber.e(e, "%s could not be deleted", what)
    }
  }
}
