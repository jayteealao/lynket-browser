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

package arun.com.chromer.data.website.stores

import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Pair
import androidx.annotation.ColorInt
import arun.com.chromer.data.common.LazyDiskCache
import arun.com.chromer.data.website.model.WebColor
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Constants
import arun.com.chromer.shared.Constants.NO_COLOR
import `in`.arunkumarsampath.diskcache.ParcelDiskCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import arun.com.chromer.shared.Privacy

/**
 * Cache store to get/put [Website] objects to disk cache.
 * Site colours are kept in a second disk cache keyed by host.
 */
@Singleton
class WebsiteDiskStore @Inject constructor(
    context: Application
) : WebsiteStore {

    // Pages, opened at first use on the IO dispatcher, never on the thread that makes the store.
    private val webSiteDiskCache = LazyDiskCache {
        ParcelDiskCache.open(context, Website::class.java, "WebSiteCache", DISK_CACHE_SIZE)
    }

    // Site colours by host, kept on disk so a site seen before has its colour after a start.
    private val colourDiskCache = LazyDiskCache {
        ParcelDiskCache.open(context, WebColor::class.java, "WebColorCache", COLOUR_CACHE_SIZE)
    }

    // Colours read or saved in this process, in front of the disk.
    private val colorCache = ConcurrentHashMap<String, WebColor>()

    override fun getWebsite(url: String): Flow<Website?> = flow {
        val webSite = try {
            webSiteDiskCache.get()?.get(url.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e)
            null
        }

        if (webSite == null) {
            Timber.d("Cache miss for: %s", url)
        } else {
            Timber.d("Cache hit for : %s", url)
        }

        emit(webSite)
    }.flowOn(Dispatchers.IO)

    /** Empties the page and colour caches; both are tried, and a failure of either is thrown after. */
    override suspend fun clearCache() {
        withContext(Dispatchers.IO) {
            colorCache.clear()
            var failure: IOException? = null
            for (cache in listOf<LazyDiskCache<*>>(webSiteDiskCache, colourDiskCache)) {
                try {
                    cache.require().clear()
                } catch (e: IOException) {
                    if (failure == null) failure = e else failure.addSuppressed(e)
                }
            }
            // A read during the clear may have put a colour back from the disk.
            colorCache.clear()
            if (failure != null) throw failure
        }
    }

    override suspend fun saveWebsite(website: Website): Website? {
        return withContext(Dispatchers.IO) {
            val result = try {
                webSiteDiskCache.get()?.set(website.url, website)
            } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
                Timber.e(e)
                null
            }

            if (result != null) {
                Timber.d("Put %s to cache", result.url)
            }

            result
        }
    }

    override suspend fun getWebsiteColor(url: String): WebColor {
        return withContext(Dispatchers.IO) {
            val host = Uri.parse(url).host.orEmpty()
            if (host.isEmpty()) return@withContext WebColor(host, NO_COLOR)
            colorCache[host] ?: readStoredColour(host)?.also { colorCache[host] = it } ?: WebColor(host, NO_COLOR)
        }
    }

    private suspend fun readStoredColour(host: String): WebColor? =
        try {
            colourDiskCache.get()?.get(host)?.takeIf { it.color != NO_COLOR }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Site colour could not be read")
            null
        }

    override suspend fun saveWebsiteColor(host: String, @ColorInt color: Int): WebColor {
        return withContext(Dispatchers.IO) {
            val webColor = WebColor(host, color)
            if (host.isEmpty()) return@withContext webColor
            colorCache[host] = webColor
            try {
                colourDiskCache.get()?.set(host, webColor)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Site colour could not be saved")
            }
            webColor
        }
    }

    override fun getWebsiteIconAndColor(website: Website, privacy: Privacy): Pair<Bitmap, Int> {
        return EMPTY_ICON_COLOR_PAIR
    }

    override fun getWebsiteRoundIconAndColor(website: Website, privacy: Privacy): Pair<Drawable, Int> {
        return EMPTY_DRAWABLE_PAIR
    }

    override fun getWebsiteIconWithPlaceholderAndColor(website: Website, privacy: Privacy): Pair<Bitmap, Int> {
        return EMPTY_ICON_COLOR_PAIR
    }

    companion object {
        val EMPTY_ICON_COLOR_PAIR: Pair<Bitmap, Int> = Pair(null, Constants.NO_COLOR)
        val EMPTY_DRAWABLE_PAIR: Pair<Drawable, Int> = Pair(null, Constants.NO_COLOR)
        // Cache size, currently set at 30 MB.
        private const val DISK_CACHE_SIZE = 1024 * 1024 * 30L
        // Site colours, 1 MB.
        private const val COLOUR_CACHE_SIZE = 1024 * 1024L
    }
}
