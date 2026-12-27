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

package arun.com.chromer.data.website

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Pair
import arun.com.chromer.data.common.qualifiers.Disk
import arun.com.chromer.data.common.qualifiers.Network
import arun.com.chromer.data.history.HistoryRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.website.model.WebColor
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.data.website.stores.WebsiteStore
import arun.com.chromer.di.hilt.IoDispatcher
import arun.com.chromer.shared.Constants.NO_COLOR
import arun.com.chromer.shared.Privacy
import arun.com.chromer.util.WebUrl
import arun.com.chromer.util.blockingWait
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Website repository implementation for managing and providing website data.
 */
@Singleton
class DefaultWebsiteRepository
@Inject
internal constructor(
  @param:Disk private val cacheStore: WebsiteStore,
  @param:Network private val webNetworkStore: WebsiteStore,
  private val historyRepository: HistoryRepository,
  private val preferencesRepository: UserPreferencesRepository,
  @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : WebsiteRepository {

  private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

  /** Network reads in flight by address; every lookup of an address joins the read that runs. */
  private val inFlight = ConcurrentHashMap<String, Deferred<Website?>>()

  /** Counts the clears of the stored pages; a read that started before a clear stores nothing after it. */
  private val generation = AtomicInteger()

  override fun getWebsite(url: String, privacy: Privacy): Flow<Website> = lookUpWebsite(url, privacy).map { it.website }

  override fun lookUpWebsite(url: String, privacy: Privacy): Flow<WebsiteLookup> =
    lookup(url, if (privacy.isIncognito) Saves.NOTHING else Saves.ALL)

  override fun fetchWebsite(url: String, privacy: Privacy): Flow<WebsiteLookup> =
    lookup(url, if (privacy.isIncognito) Saves.NOTHING else Saves.CACHE_ONLY, readsStores = false)

  override fun getWebsiteWithoutHistory(url: String, privacy: Privacy): Flow<Website> =
    lookup(url, if (privacy.isIncognito) Saves.NOTHING else Saves.CACHE_ONLY).map { it.website }

  override fun getWebsiteWithoutSaving(url: String): Flow<Website> =
    lookUpWebsite(url, Privacy.Incognito).map { it.website }

  /** What one read of a website may store. */
  private enum class Saves {
    /** The visit goes to history, and a page read from the network to the cache too. */
    ALL,

    /** Only a page read from the network goes to the cache; nothing goes to history. */
    CACHE_ONLY,

    /** Nothing: an incognito read. */
    NOTHING,
  }

  /**
   * The one chain of a website read: the cache, then history, then the network, and the bare
   * address when nothing answers, which is a failed fetch. A history row without details does
   * not answer, since the page may not have been fetched on that visit, so the network is read
   * again. [saves] says what the read stores; with [readsStores] false it skips the cache and
   * history and reads the network only. A page read from the network that may be cached also
   * saves the theme colour it declares for its site, unless [savesColour] is false.
   */
  private fun lookup(
    url: String,
    saves: Saves,
    readsStores: Boolean = true,
    savesColour: Boolean = true,
  ): Flow<WebsiteLookup> = flow {
    val startedIn = generation.get()
    val known = if (readsStores) {
      cacheStore.getWebsite(url).filterNotNull().firstOrNull()
        ?: readHistory(url)?.takeIf { it.hasDetails() }
    } else {
      null
    }
    if (known != null) {
      if (saves == Saves.ALL) {
        launchLogged(url, "History write") { if (generation.get() == startedIn) historyRepository.insert(known) }
      }
      emit(WebsiteLookup(known, fetchFailed = false, fromNetwork = false))
      return@flow
    }

    val remote = readNetwork(url)
    if (remote != null) {
      if (saves != Saves.NOTHING) {
        launchLogged(url, "Page write") {
          if (fullIncognitoOn() || generation.get() != startedIn) return@launchLogged
          cacheStore.saveWebsite(remote)
          if (savesColour) saveOwnColour(remote)
          if (saves == Saves.ALL) historyRepository.insert(remote)
        }
      }
      emit(WebsiteLookup(remote, fetchFailed = false))
      return@flow
    }

    // Nothing found: the page could not be fetched. The visit still goes to history, but the
    // bare address is not cached, so a later lookup fetches the page again.
    if (saves == Saves.ALL) {
      launchLogged(url, "History write") { if (generation.get() == startedIn) historyRepository.insert(Website(url)) }
    }
    emit(WebsiteLookup(Website(url), fetchFailed = true))
  }.catch { throwable ->
    Timber.e(throwable)
    emit(WebsiteLookup(Website(url), fetchFailed = true))
  }.flowOn(ioDispatcher)

  /**
   * The page read from the network, shared by every caller that asks while one read of the same
   * address runs, so the page is fetched once. The read runs in the repository's scope: a caller
   * that is cancelled stops waiting, and the read goes on for the others. It stores nothing; each
   * caller decides what it stores. A failure reaches every waiter.
   */
  private suspend fun readNetwork(url: String): Website? {
    val key = url.trim()
    val read = inFlight[key] ?: run {
      // Made lazy and started only after it is in the map, so its removal can never run while
      // the map is still adding it.
      val fresh = scope.async(start = CoroutineStart.LAZY) {
        webNetworkStore.getWebsite(url).filterNotNull().firstOrNull()
      }
      val running = inFlight.putIfAbsent(key, fresh)
      if (running != null) {
        fresh.cancel()
        running
      } else {
        fresh.invokeOnCompletion { inFlight.remove(key, fresh) }
        fresh.start()
        fresh
      }
    }
    return read.await()
  }

  /**
   * Runs a background write of a read on the repository's scope. A failure, such as a full disk or
   * a closed database, is logged with the host only and never reaches the thread's handler.
   */
  private fun launchLogged(url: String, what: String, block: suspend () -> Unit) {
    scope.launch {
      try {
        block()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Timber.e(e, "%s failed for %s", what, WebUrl.hostForLog(url))
      }
    }
  }

  /** The history row of [url], or null when history cannot be read: the lookup then reads the network. */
  private suspend fun readHistory(url: String): Website? =
    try {
      historyRepository.get(Website(url))
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Timber.e(e, "History could not be read for %s", WebUrl.hostForLog(url))
      null
    }

  /**
   * True while incognito is on, by the tile or by the History screen: then no read stores anything,
   * also one from a normal page that was open before incognito was turned on. Read in the coroutine
   * of each write, so a read that started just before the switch stores nothing after it.
   */
  private suspend fun fullIncognitoOn(): Boolean =
    preferencesRepository.userPreferencesFlow.first().fullIncognitoMode

  /**
   * A parsed page always has a canonical address, so a page without a title has details too. A file
   * that is not a page, such as an image, has none; the cache keeps its answer.
   */
  private fun Website.hasDetails(): Boolean =
    listOf(title, faviconUrl, canonicalUrl, themeColor).any { !it.isNullOrEmpty() }

  /**
   * The stored colour of the address's site. The caller, often the main thread on a link open,
   * waits at most [COLOUR_WAIT_MS]: a slow first read of the colour store answers [NO_COLOR] and
   * goes on, so the next open of the site has it. A site with no stored colour is looked up in
   * the background.
   */
  override fun getWebsiteColorSync(url: String, privacy: Privacy): Int {
    if (privacy.isIncognito) return NO_COLOR
    val read = scope.async { readColour(url, privacy) }
    return blockingWait("WebsiteRepository.getWebsiteColorSync") {
      withTimeoutOrNull(COLOUR_WAIT_MS) { read.await() } ?: NO_COLOR
    }
  }

  private suspend fun readColour(url: String, privacy: Privacy): Int {
    val colour = try {
      cacheStore.getWebsiteColor(url).color
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Timber.e(e, "Site colour could not be read for %s", WebUrl.hostForLog(url))
      return NO_COLOR
    }
    if (colour == NO_COLOR) launchLogged(url, "Site colour lookup") { saveWebColor(url, privacy) }
    return colour
  }

  /**
   * Saves the theme colour that a page fetched on a visit declares for its site, so a stored
   * colour follows a site that changed its theme. Called only where the page may be cached.
   */
  private suspend fun saveOwnColour(website: Website) {
    val colour = website.themeColor()
    val host = Uri.parse(website.url).host.orEmpty()
    if (colour != NO_COLOR && host.isNotEmpty()) cacheStore.saveWebsiteColor(host, colour)
  }

  override suspend fun saveWebColor(url: String, privacy: Privacy): WebColor {
    if (privacy.isIncognito || fullIncognitoOn()) return WebColor("", NO_COLOR)
    val startedIn = generation.get()
    // The lookup saves no colour of its own: this read saves the one it settles on below.
    val webSite = lookup(url, Saves.CACHE_ONLY, savesColour = false).first().website
    val host = Uri.parse(webSite.url).host.orEmpty()

    val color = webSite.themeColor().takeIf { it != NO_COLOR } ?: getWebsiteIconAndColor(webSite, privacy).second
    // Read again after the fetch: incognito may have been turned on while the page was read.
    if (color == NO_COLOR || host.isEmpty() || fullIncognitoOn() || generation.get() != startedIn) {
      return WebColor("", NO_COLOR)
    }
    return cacheStore.saveWebsiteColor(host, color)
  }

  override suspend fun clearCache() {
    generation.incrementAndGet()
    cacheStore.clearCache()
  }

  override fun getWebsiteIconAndColor(website: Website, privacy: Privacy): Pair<Bitmap, Int> {
    return webNetworkStore.getWebsiteIconAndColor(website, privacy)
  }

  override fun getWebsiteRoundIconAndColor(website: Website, privacy: Privacy): Pair<Drawable, Int> {
    return webNetworkStore.getWebsiteRoundIconAndColor(website, privacy)
  }

  override fun getWebsiteIconWithPlaceholderAndColor(website: Website, privacy: Privacy): Pair<Bitmap, Int> {
    return webNetworkStore.getWebsiteIconWithPlaceholderAndColor(website, privacy)
  }

  private companion object {
    /** The longest a caller of [getWebsiteColorSync] waits for the colour store. */
    const val COLOUR_WAIT_MS = 100L
  }
}
