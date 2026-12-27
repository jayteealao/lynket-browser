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

package arun.com.chromer.data.webarticle

import arun.com.chromer.data.StoreGuard
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository.UserPreferences
import arun.com.chromer.data.webarticle.model.WebArticle
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Test

/**
 * The reader stores a normal article and never an incognito one, nor any article read while
 * incognito is on, also when incognito was turned on while the article was being read.
 */
class DefaultWebArticleRepositoryTest {

  private val url = "https://example.com/story"
  private val settings = MutableStateFlow(UserPreferences())
  private val network = FakeStore().apply { article = readable(url, "A story") }
  private val cache = FakeStore()
  private val repository = DefaultWebArticleRepository(
    network,
    cache,
    StoreGuard(mockk<UserPreferencesRepository> { every { userPreferencesFlow } returns settings }),
  )

  @Test
  fun anIncognitoArticleIsShownAndNotStored() = runBlocking<Unit> {
    val read = repository.getWebArticle(url, privacy = Privacy.Incognito).first()

    assertThat(read.title).isEqualTo("A story")
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun aNormalArticleIsStoredOnce() = runBlocking<Unit> {
    val read = repository.getWebArticle(url, privacy = Privacy.Normal).first()

    assertThat(read.title).isEqualTo("A story")
    assertThat(cache.saves.map { it.url }).containsExactly(url)
  }

  @Test
  fun aNormalArticleReadWhileIncognitoIsOnIsNotStored() = runBlocking<Unit> {
    settings.value = UserPreferences(fullIncognitoMode = true)

    repository.getWebArticle(url, privacy = Privacy.Normal).first()

    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun anArticleWhoseReadOutlivesTheSwitchToIncognitoIsNotStored() = runBlocking<Unit> {
    network.onRead = { settings.value = UserPreferences(fullIncognitoMode = true) }

    repository.getWebArticle(url, privacy = Privacy.Normal).first()

    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun aRedirectedArticleIsStoredUnderTheAddressItIsReadBy() = runBlocking<Unit> {
    network.article = readable("https://example.com/final", "A story")

    repository.getWebArticle(url, privacy = Privacy.Normal).first()

    assertThat(cache.savedUnder).containsExactly(url)
  }

  @Test
  fun anArticleReadDuringADeleteOfTheStoredArticlesIsNotStoredAfterIt() = runBlocking<Unit> {
    network.onRead = { runBlocking { repository.clearCache() } }

    repository.getWebArticle(url, privacy = Privacy.Normal).first()

    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun aStoredArticleIsReadWithoutTheNetwork() = runBlocking<Unit> {
    cache.article = readable(url, "Kept")

    assertThat(repository.getWebArticle(url, privacy = Privacy.Incognito).first().title).isEqualTo("Kept")
    assertThat(network.reads).isEqualTo(0)
  }

  @Test
  fun anArticleTheReaderCannotShowIsShownAndNotStored() = runBlocking<Unit> {
    network.article = WebArticle(url).apply { title = "No blocks" }

    val read = repository.getWebArticle(url, privacy = Privacy.Normal).first()

    assertThat(read.title).isEqualTo("No blocks")
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun aStoredArticleTheReaderCannotShowIsSkippedAndTheNetworkRead() = runBlocking<Unit> {
    cache.article = WebArticle(url).apply { title = "Stored without blocks" }

    val read = repository.getWebArticle(url, privacy = Privacy.Normal).first()

    assertThat(read.title).isEqualTo("A story")
    assertThat(network.reads).isEqualTo(1)
  }

  /** An article with one paragraph, which the reader can show. */
  private fun readable(address: String, heading: String) = WebArticle(address).apply {
    title = heading
    elements = Jsoup.parse("<p>A paragraph</p>").body().children()
  }

  private class FakeStore : WebArticleStore {
    var article: WebArticle? = null
    var onRead: () -> Unit = {}
    var reads = 0
    val saves = mutableListOf<WebArticle>()
    val savedUnder = mutableListOf<String>()

    override suspend fun getWebArticle(url: String): WebArticle? {
      reads++
      onRead()
      return article
    }

    override suspend fun saveWebArticle(webSite: WebArticle, url: String): WebArticle {
      saves += webSite
      savedUnder += url
      return webSite
    }
  }
}
