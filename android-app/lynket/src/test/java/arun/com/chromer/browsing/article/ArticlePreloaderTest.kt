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
import android.os.Looper
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository.UserPreferences
import arun.com.chromer.data.webarticle.DefaultWebArticleRepository
import arun.com.chromer.data.webarticle.WebArticleStore
import arun.com.chromer.data.webarticle.model.WebArticle
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.Collections

/** A preload really reads the article of a normal link and stores it, and says when there is none. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ArticlePreloaderTest {

  private val url = "https://example.com/story"
  private val network = FakeStore().apply { article = WebArticle(url).apply {
    title = "A story"
    elements = Jsoup.parse("<p>A paragraph</p>").body().children()
  } }
  private val cache = FakeStore()
  private val preloader = ArticlePreloader(
    DefaultWebArticleRepository(
      network,
      cache,
      StoreGuard(mockk<UserPreferencesRepository> { every { userPreferencesFlow } returns flowOf(UserPreferences()) }),
    ),
  )

  @Test
  fun aSuspendingPreloadReadsTheNetworkOnceAndStoresTheArticle() = runBlocking<Unit> {
    assertThat(preloader.preloadArticleSuspend(Uri.parse(url), privacy = Privacy.Normal)).isTrue()

    assertThat(network.reads).isEqualTo(1)
    assertThat(cache.saves.map { it.url }).containsExactly(url)
  }

  @Test
  fun aPreloadWithAListenerStoresTheArticleAndReportsSuccess() {
    val results = Collections.synchronizedList(mutableListOf<Boolean>())

    preloader.preloadArticle(Uri.parse(url), privacy = Privacy.Normal) { results += it }
    val deadline = System.currentTimeMillis() + 5_000
    while (results.isEmpty() && System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
      Thread.yield()
    }

    assertThat(results).containsExactly(true)
    assertThat(network.reads).isEqualTo(1)
    assertThat(cache.saves.map { it.url }).containsExactly(url)
  }

  @Test
  fun twoPreloadsOfOneAddressAtOnceReadItOnce() = runBlocking<Unit> {
    network.gate = CompletableDeferred()

    val first = async(Dispatchers.IO) { preloader.preloadArticleSuspend(Uri.parse(url), privacy = Privacy.Normal) }
    val second = async(Dispatchers.IO) { preloader.preloadArticleSuspend(Uri.parse(url), privacy = Privacy.Normal) }
    withTimeout(5_000) { while (network.reads == 0) delay(10) }
    delay(200)
    network.gate!!.complete(Unit)

    assertThat(first.await()).isTrue()
    assertThat(second.await()).isTrue()
    assertThat(network.reads).isEqualTo(1)
    assertThat(cache.saves).hasSize(1)
  }

  @Test
  fun aPreloadAfterAFinishedOneReadsAgain() = runBlocking<Unit> {
    preloader.preloadArticleSuspend(Uri.parse(url), privacy = Privacy.Normal)
    cache.article = null

    preloader.preloadArticleSuspend(Uri.parse(url), privacy = Privacy.Normal)

    assertThat(network.reads).isEqualTo(2)
  }

  @Test
  fun anIncognitoPreloadReadsNothingAndStoresNothing() = runBlocking<Unit> {
    assertThat(preloader.preloadArticleSuspend(Uri.parse(url), Privacy.Incognito)).isFalse()

    assertThat(network.reads).isEqualTo(0)
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun aPageWithNoArticleIsNoSuccess() = runBlocking<Unit> {
    network.article = null

    assertThat(preloader.preloadArticleSuspend(Uri.parse(url), privacy = Privacy.Normal)).isFalse()
    assertThat(cache.saves).isEmpty()
  }

  private class FakeStore : WebArticleStore {
    @Volatile var article: WebArticle? = null
    @Volatile var reads = 0
    @Volatile var gate: CompletableDeferred<Unit>? = null
    val saves: MutableList<WebArticle> = Collections.synchronizedList(mutableListOf())
    val savedUnder: MutableList<String> = Collections.synchronizedList(mutableListOf())

    override suspend fun getWebArticle(url: String): WebArticle? {
      reads++
      gate?.await()
      return article
    }

    override suspend fun saveWebArticle(webSite: WebArticle, url: String): WebArticle {
      saves += webSite
      savedUnder += url
      return webSite
    }
  }
}
