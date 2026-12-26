// Phase 8: Converted from RxJava to Kotlin Coroutines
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

package arun.com.chromer.browsing.article

import android.net.Uri
import androidx.annotation.MainThread
import arun.com.chromer.data.webarticle.WebArticleRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import arun.com.chromer.shared.Privacy
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Preloads the article of a normal link in the background, so the reader opens it from the store.
 * An incognito link is never preloaded: a preload of one returns false before any read.
 */
@Singleton
class ArticlePreloader @Inject constructor(
    private val webArticleRepository: WebArticleRepository
) {
    // Use a supervisor job so failures don't cancel other preload operations
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Preloads the article of [uri] and calls [listener] on the main thread with whether an article
     * was read and stored.
     */
    fun preloadArticle(uri: Uri, privacy: Privacy, listener: ArticlePreloadListener?) {
        scope.launch {
            val success = preloadArticleSuspend(uri, privacy)
            withContext(Dispatchers.Main) {
                listener?.onComplete(success)
            }
        }
    }

    /** The preloads that run, by address: a second preload of an address joins the first. */
    private val running = ConcurrentHashMap<String, Deferred<Boolean>>()

    /**
     * Preloads the article of [uri]; true when an article was read and stored. A preload of an
     * address that is already being preloaded waits for that one instead of reading it again. An
     * incognito article is never read ahead, since the read would store it.
     */
    suspend fun preloadArticleSuspend(uri: Uri, privacy: Privacy): Boolean {
        if (privacy.isIncognito) return false
        val url = uri.toString()
        val preload = running.computeIfAbsent(url) {
            scope.async(start = CoroutineStart.LAZY) { load(url) }.also { started ->
                started.invokeOnCompletion { running.remove(url, started) }
            }
        }
        preload.start()
        return preload.await()
    }

    private suspend fun load(url: String): Boolean = try {
        webArticleRepository.getWebArticle(url, Privacy.Normal).firstOrNull() != null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.e(e, "Article preload failed")
        false
    }

    /**
     * Listener for article preload completion.
     * Marked as 'fun interface' to enable SAM conversion for lambda usage.
     */
    fun interface ArticlePreloadListener {
        /**
         * Called when preload process has been completed. Can rely on [success] to know
         * whether it was success or not.
         *
         * @param success true if success, else false.
         */
        @MainThread
        fun onComplete(success: Boolean)
    }
}
