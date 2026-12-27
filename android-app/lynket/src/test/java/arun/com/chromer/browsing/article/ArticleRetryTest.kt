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

package arun.com.chromer.browsing.article

import arun.com.chromer.data.StoreGuard
import android.app.Application
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository.UserPreferences
import arun.com.chromer.data.webarticle.DefaultWebArticleRepository
import arun.com.chromer.data.webarticle.WebArticleStore
import arun.com.chromer.data.webarticle.model.WebArticle
import arun.com.chromer.home.MainDispatcherRule
import arun.com.chromer.search.provider.SearchProvider
import arun.com.chromer.search.provider.SearchProviders
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.jsoup.Jsoup
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * An article the reader could not show is not kept, so Retry reads the page again and shows the
 * article the page has by then; on the reader's view model over the real article repository.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ArticleRetryTest {

  private val dispatcher = StandardTestDispatcher()

  @get:Rule
  val mainDispatcherRule = MainDispatcherRule(dispatcher)

  private val url = "https://example.com/story"
  private val network = MemoryStore()
  private val cache = MemoryStore()
  private val repository = DefaultWebArticleRepository(
    network,
    cache,
    StoreGuard(mockk<UserPreferencesRepository> { every { userPreferencesFlow } returns flowOf(UserPreferences()) }),
  )
  private val providers = mockk<SearchProviders> {
    every { selectedProvider } returns flowOf(SearchProvider("Duck Duck Go", Uri.EMPTY, "https://duckduckgo.com/?q="))
  }

  @Test
  fun retryAfterAnUnreadableArticleReadsThePageAgain() = runTest(dispatcher) {
    network.article = WebArticle(url).apply { title = "Not yet" }
    val vm = BrowsingArticleViewModel(repository, providers, SavedStateHandle(), dispatcher)

    vm.load(url, privacy = Privacy.Normal)
    assertThat(vm.state.first { it != ReaderState.Loading }).isEqualTo(ReaderState.Error)

    network.article = WebArticle(url).apply {
      title = "A story"
      elements = Jsoup.parse("<p>A paragraph</p>").body().children()
    }
    vm.retry()
    val after = vm.state.first { it != ReaderState.Loading }

    assertThat(after).isInstanceOf(ReaderState.Content::class.java)
    assertThat((after as ReaderState.Content).article.title).isEqualTo("A story")
    assertThat(network.reads).isEqualTo(2)
  }

  /** A store in memory: it gives what it holds and keeps what it is given. */
  private class MemoryStore : WebArticleStore {
    @Volatile var article: WebArticle? = null
    @Volatile var reads = 0

    override suspend fun getWebArticle(url: String): WebArticle? {
      reads++
      return article
    }

    override suspend fun saveWebArticle(webSite: WebArticle, url: String): WebArticle {
      article = webSite
      return webSite
    }
  }
}
