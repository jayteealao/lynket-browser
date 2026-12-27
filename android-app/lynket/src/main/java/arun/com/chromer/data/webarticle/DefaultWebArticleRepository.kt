// Phase 8: Converted from RxJava to Kotlin Flows/Coroutines
/*
 *
 *  Lynket
 *
 *  Copyright (C) 2022 Arunkumar
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package arun.com.chromer.data.webarticle

import arun.com.chromer.browsing.article.hasReaderBlocks
import arun.com.chromer.data.common.qualifiers.Disk
import arun.com.chromer.data.common.qualifiers.Network
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.webarticle.model.WebArticle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import arun.com.chromer.shared.Privacy
import timber.log.Timber
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 7: Converted from Java to Kotlin
 *
 * Website repository implementation for managing and providing website data.
 * Uses network and cache stores with fallback strategy.
 */
@Singleton
class DefaultWebArticleRepository @Inject constructor(
    @Network private val articleNetworkStore: WebArticleStore,
    @Disk private val articleCacheStore: WebArticleStore,
    private val preferencesRepository: UserPreferencesRepository,
) : WebArticleRepository {

    /** Counts the clears; a read that started before a clear stores nothing after it. */
    private val generation = AtomicInteger()

    override fun getWebArticle(url: String, privacy: Privacy): Flow<WebArticle> = flow {
        val startedIn = generation.get()
        // A stored article the reader cannot show (stored before unreadable ones were kept out) is
        // a miss, so the page is read again.
        val cachedArticle = articleCacheStore.getWebArticle(url)?.takeIf { it.hasReaderBlocks() }
        if (cachedArticle != null) {
            Timber.d("Cache hit for article")
            emit(cachedArticle)
            return@flow
        }
        Timber.d("Cache miss for article")
        val networkArticle = articleNetworkStore.getWebArticle(url) ?: return@flow
        // Read after the fetch, right before the write: incognito may have been turned on, or the
        // stored articles deleted, meanwhile. The article is stored under the address it is read by,
        // so a redirected page is found on the next read.
        // An article the reader cannot show is shown as the error, and not stored, so Retry reads
        // the page again.
        val stores = networkArticle.hasReaderBlocks() && !privacy.isIncognito && generation.get() == startedIn &&
            !preferencesRepository.userPreferencesFlow.first().fullIncognitoMode
        emit(if (stores) articleCacheStore.saveWebArticle(networkArticle, url) else networkArticle)
    }.flowOn(Dispatchers.IO)

    override suspend fun clearCache() {
        generation.incrementAndGet()
        articleCacheStore.clearCache()
    }
}
