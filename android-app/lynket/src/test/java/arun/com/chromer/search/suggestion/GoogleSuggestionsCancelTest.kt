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

package arun.com.chromer.search.suggestion

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import arun.com.chromer.data.history.HistoryRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.home.MainDispatcherRule
import arun.com.chromer.search.provider.SearchProviders
import arun.com.chromer.search.suggestion.items.SuggestionType
import arun.com.chromer.settings.Preferences
import arun.com.chromer.util.Utils
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * A suggestions request to a server that never answers is stopped at once when the text changes,
 * and a server that closes the connection gives no suggestions and no crash.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GoogleSuggestionsCancelTest {

  @get:Rule
  val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher())

  private val realSuggestUrl = GoogleSuggestionsApi.suggestUrl
  private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
  private val accepted = CopyOnWriteArrayList<Socket>()

  /** Accepts each connection, then answers nothing ([hang]) or closes it at once. */
  private fun serve(hang: Boolean) {
    thread(isDaemon = true) {
      while (!server.isClosed) {
        val socket = runCatching { server.accept() }.getOrNull() ?: break
        if (hang) accepted += socket else socket.close()
      }
    }
    GoogleSuggestionsApi.suggestUrl = "http://127.0.0.1:${server.localPort}/complete/search"
  }

  @After
  fun tearDown() {
    GoogleSuggestionsApi.suggestUrl = realSuggestUrl
    server.close()
    accepted.forEach { runCatching { it.close() } }
  }

  @Test(timeout = 10_000)
  fun aCancelledRequestEndsAtOnce() = runBlocking {
    serve(hang = true)
    val request = launch(Dispatchers.Default) { GoogleSuggestionsApi.getSuggestions("kotlin") }
    delay(200)

    val cancelledAt = System.nanoTime()
    request.cancelAndJoin()
    val waitedMs = (System.nanoTime() - cancelledAt) / 1_000_000

    assertThat(waitedMs).isLessThan(1_000L)
  }

  @Test(timeout = 10_000)
  fun aClosedConnectionGivesNoSuggestions() = runBlocking {
    serve(hang = false)

    assertThat(GoogleSuggestionsApi.getSuggestions("kotlin")).isEmpty()
  }

  @Test(timeout = 10_000)
  fun theNextTextIsNotHeldByAHungRequest() = runBlocking {
    serve(hang = true)
    mockkObject(Utils)
    try {
      every { Utils.isOnline(any()) } returns true
      every { Utils.getClipBoardText(any()) } returns null
      val page = Website().apply { url = "https://example.com/abcd"; title = "abcd page" }
      val history = mockk<HistoryRepository> {
        coEvery { search(any()) } answers { if (firstArg<String>() == "abcd") listOf(page) else emptyList() }
      }
      val preferences = mockk<Preferences> {
        every { fullIncognitoMode() } returns false
        every { searchEngineChanges() } returns flowOf(SearchProviders.GOOGLE)
      }
      val engine = SuggestionsEngine(ApplicationProvider.getApplicationContext(), history, preferences)
      var typedAt = 0L

      val rows = async(Dispatchers.Default) {
        withTimeout(8_000) {
          with(engine) {
            flow {
              emit("ab")
              delay(300)
              typedAt = System.nanoTime()
              emit("abcd")
            }.suggestionsTransformer(webSuggestions = true)
              .first { (type, items) -> type == SuggestionType.HISTORY && items.isNotEmpty() }
          }
        }
      }.await()
      val waitedMs = (System.nanoTime() - typedAt) / 1_000_000

      assertThat(rows.second.single().subTitle).isEqualTo("https://example.com/abcd")
      assertThat(waitedMs).isLessThan(1_000L)
    } finally {
      unmockkObject(Utils)
    }
  }
}
