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
import android.util.Pair
import arun.com.chromer.data.website.model.WebColor
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Privacy
import kotlinx.coroutines.flow.Flow

/**
 * A website read, whether its page could not be fetched, and whether the page was read from the
 * network now ([fromNetwork] false: the details were already known, from the cache or history).
 */
data class WebsiteLookup(val website: Website, val fetchFailed: Boolean, val fromNetwork: Boolean = true)

/**
 * Interface definition of Website repository which is responsible for providing
 * [Website] instances containing useful website information.
 * Will use a combination of disk cache and network parsing to provide requested website's data.
 */
interface WebsiteRepository {
  /**
   * Reads the website from the cache, history and the network. A normal read records the visit in
   * history and a network result in the cache; an incognito read writes nothing.
   */
  fun getWebsite(url: String, privacy: Privacy): Flow<Website>

  /**
   * Reads the website like [getWebsite], and tells whether the page could not be fetched:
   * [WebsiteLookup.fetchFailed] is true when no store had it and the network gave nothing or
   * failed, and then [WebsiteLookup.website] holds only the address.
   */
  fun lookUpWebsite(url: String, privacy: Privacy): Flow<WebsiteLookup>

  /**
   * Reads the page of [url] from the network only, and tells whether it could not be fetched. The
   * page goes to the cache, or nowhere when incognito, and no visit goes to history: a web head
   * whose site is already known reads its page this way after [lookUpWebsite] recorded the visit.
   */
  fun fetchWebsite(url: String, privacy: Privacy): Flow<WebsiteLookup>

  /**
   * Reads the website from the cache, history and the network, and writes no history row; a
   * normal read still stores a network result in the cache, an incognito read stores nothing.
   */
  fun getWebsiteWithoutHistory(url: String, privacy: Privacy): Flow<Website>

  /**
   * Reads the website from the cache, history and the network, and writes neither a history
   * row nor a cache entry, for a page that must leave no trace (an incognito page).
   */
  fun getWebsiteWithoutSaving(url: String): Flow<Website>

  /** The stored colour of the site of [url]; an incognito page has none, and none is looked up. */
  fun getWebsiteColorSync(url: String, privacy: Privacy): Int

  /** Reads and stores the colour of the site of [url]; an incognito page stores nothing. */
  suspend fun saveWebColor(url: String, privacy: Privacy): WebColor

  suspend fun clearCache()

  fun getWebsiteIconAndColor(website: Website): Pair<Bitmap, Int>

  fun getWebsiteRoundIconAndColor(website: Website, incognito: Boolean = false): Pair<Drawable, Int>

  fun getWebsiteIconWithPlaceholderAndColor(website: Website, incognito: Boolean = false): Pair<Bitmap, Int>
}
