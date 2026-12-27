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

// Phase 8: Converted from RxJava to Kotlin Coroutines
package arun.com.chromer.search.suggestion

import android.app.Application
import arun.com.chromer.R
import arun.com.chromer.data.history.HistoryRepository
import arun.com.chromer.search.provider.SearchProviders
import arun.com.chromer.search.suggestion.items.SuggestionItem
import arun.com.chromer.search.suggestion.items.SuggestionItem.*
import arun.com.chromer.search.suggestion.items.SuggestionType
import arun.com.chromer.search.suggestion.items.SuggestionType.*
import arun.com.chromer.settings.Preferences
import arun.com.chromer.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Helper class that collates suggestions from multiple sources and publishes them in a single stream.
 */
@Singleton
class SuggestionsEngine
@Inject
constructor(
  private var application: Application,
  private val historyRepository: HistoryRepository,
  private val preferences: Preferences,
) {
  private val suggestionsDebounce = 200L

  private companion object {
    /** How long the search engine is awaited before it counts as not Google. */
    const val ENGINE_READ_TIMEOUT_MS = 500L
  }

  /**
   * Trims and filters empty strings in stream.
   */
  private fun Flow<String>.emptyStringFilter(): Flow<String> = this
    .map { it.trim { query -> query <= ' ' } }
    .filter { it.isNotEmpty() }

  /**
   * The clipboard rows: the copied text and each web link in it. Only the clipboard read is on the
   * main thread; the links are looked for on the collector's thread.
   */
  private fun deviceSuggestions(): Flow<List<SuggestionItem>> = flow {
    emit(Utils.getClipBoardText(application) ?: "")
  }.flowOn(Dispatchers.Main)
    .map { copiedText ->
      if (copiedText.isEmpty()) {
        emptyList()
      } else {
        val fullCopiedText = CopySuggestionItem(
          copiedText.trim(),
          application.getString(R.string.text_you_copied)
        )
        val extractedLinks = Utils.findURLs(copiedText)
          .map {
            CopySuggestionItem(it, application.getString(R.string.link_you_copied))
          }
        (extractedLinks + fullCopiedText).distinctBy { it.title.trim() }
      }
    }

  /**
   * Converts a stream of strings into stream of list of suggestions items collated from device's
   * clipboard, history and google suggestions. Google is asked only with Google chosen as the
   * search engine and incognito off, read for each query; with [webSuggestions] false (or in
   * incognito, or with another engine) the text never leaves the phone, and only the clipboard and
   * History rows come.
   */
  fun Flow<String>.suggestionsTransformer(webSuggestions: Boolean = true): Flow<Pair<SuggestionType, List<SuggestionItem>>> =
    this.emptyStringFilter()
      .flatMapLatest { query ->
        val mayAskGoogle = webSuggestions && !preferences.fullIncognitoMode()
        listOfNotNull(
          deviceSuggestions().map { COPY to it },
          if (mayAskGoogle) {
            // The engine is read inside this branch, so an unreadable preferences snapshot holds
            // back only Google (treated as another engine after the wait), never the other rows.
            flow {
              val engine = withTimeoutOrNull(ENGINE_READ_TIMEOUT_MS) {
                preferences.searchEngineChanges().first()
              }
              if (engine == SearchProviders.GOOGLE) {
                emitAll(flow { emit(query) }.googleTransformer().map { GOOGLE to it })
              }
            }.flowOn(Dispatchers.IO)
          } else {
            null
          },
          flow { emit(query) }
            .historyTransformer()
            .map { HISTORY to it }
        ).merge()
      }
      .flowOn(Dispatchers.Default)

  /**
   * Fetches suggestions from Google and converts it to GoogleSuggestionItem
   */
  private fun Flow<String>.googleTransformer(): Flow<List<SuggestionItem>> {
    return if (!Utils.isOnline(application)) {
      flowOf(emptyList())
    } else {
      this.flatMapLatest { query ->
        flow {
          val suggestions = GoogleSuggestionsApi.getSuggestions(query, 5)
          emit(suggestions.map { GoogleSuggestionItem(it) })
        }.catch { e ->
          Timber.e(e)
          emit(emptyList())
        }
      }
    }
  }

  /**
   * Fetches matching items from History database and converts them to list of suggestions.
   */
  private fun Flow<String>.historyTransformer(): Flow<List<SuggestionItem>> =
    this.debounce(suggestionsDebounce)
      .flatMapLatest { query ->
        flow { emit(historyRepository.search(query)) }
      }
      .map { websites ->
        websites.asSequence()
          .map { website ->
            HistorySuggestionItem(
              website,
              website.safeLabel(),
              website.url
            )
          }.take(4).toList()
      }
      .catch { emit(emptyList()) }
}
