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

// Phase 8.7: Converted from RxJava to Kotlin Flows/Coroutines

package arun.com.chromer.search.suggestion

import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import timber.log.Timber
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/**
 * Simple Google Suggestions API implementation using HttpURLConnection.
 * Replaces the deprecated in.arunkumarsampath.suggestions library.
 * Converted to use Kotlin Coroutines instead of RxJava.
 */
object GoogleSuggestionsApi {

  private const val GOOGLE_SUGGEST_URL = "https://suggestqueries.google.com/complete/search"

  /** The address asked for suggestions; a test points it at a local server. */
  @VisibleForTesting
  internal var suggestUrl = GOOGLE_SUGGEST_URL

  /**
   * Fetches suggestions from Google for the given query, on the IO threads.
   *
   * A cancel returns at once: the request is not waited for, and its connection is closed on an
   * IO thread so the blocked read ends. A cancel that comes before the request starts sends
   * nothing.
   *
   * @param query The search query
   * @param maxResults Maximum number of suggestions to return (default 5)
   * @return List of suggestion strings, empty when the request fails
   */
  suspend fun getSuggestions(query: String, maxResults: Int = 5): List<String> {
    if (query.isBlank()) {
      return emptyList()
    }
    val urlString = "$suggestUrl?client=firefox&q=${URLEncoder.encode(query, "UTF-8")}"
    val io = Dispatchers.IO.asExecutor()
    return suspendCancellableCoroutine { continuation ->
      val open = AtomicReference<HttpURLConnection?>()
      continuation.invokeOnCancellation {
        // Closing a socket is network work, and the cancel may come from the main thread.
        io.execute { open.getAndSet(null)?.disconnect() }
      }
      io.execute {
        if (!continuation.isActive) return@execute
        val result = try {
          val connection = URL(urlString).openConnection() as HttpURLConnection
          open.set(connection)
          if (continuation.isActive) read(connection, maxResults) else emptyList()
        } catch (e: Exception) {
          Timber.w("Google suggestions failed: %s", e.javaClass.simpleName)
          emptyList()
        } finally {
          open.getAndSet(null)?.disconnect()
        }
        // Ignored when the caller was cancelled meanwhile.
        continuation.resume(result)
      }
    }
  }

  private fun read(connection: HttpURLConnection, maxResults: Int): List<String> {
    connection.requestMethod = "GET"
    connection.connectTimeout = 5000
    connection.readTimeout = 5000
    connection.setRequestProperty("User-Agent", "Mozilla/5.0")

    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
      return emptyList()
    }

    val response = BufferedReader(InputStreamReader(connection.inputStream)).use { it.readText() }

    // Parse JSON response - format is: ["query", ["suggestion1", "suggestion2", ...]]
    val jsonArray = JSONArray(response)
    if (jsonArray.length() < 2) {
      return emptyList()
    }

    val suggestions = jsonArray.getJSONArray(1)
    return (0 until minOf(suggestions.length(), maxResults)).map { suggestions.getString(it) }
  }

  /**
   * Flow transformer that fetches Google suggestions for each query string.
   * Usage: queryFlow.suggestionsFlow(maxResults)
   *
   * @param maxResults Maximum number of suggestions to return
   * @return Flow transformer that converts query strings to suggestion lists
   */
  fun Flow<String>.suggestionsFlow(maxResults: Int = 5): Flow<List<String>> {
    return this.map { query ->
      getSuggestions(query, maxResults)
    }.catch {
      emit(emptyList())
    }
  }
}
