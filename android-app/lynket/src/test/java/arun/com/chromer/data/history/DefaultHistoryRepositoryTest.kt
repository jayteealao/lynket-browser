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

package arun.com.chromer.data.history

import arun.com.chromer.data.StoreGuard
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository.UserPreferences
import arun.com.chromer.data.website.model.Website
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * One rule for incognito and History: nothing is recorded while incognito is on, whether the tile
 * or the History screen turned it on, and nothing while the History switch is off.
 */
class DefaultHistoryRepositoryTest {

  private val settings = MutableStateFlow(UserPreferences())
  private val store = RecordingStore()
  private val repository = DefaultHistoryRepository(
    store,
    StoreGuard(mockk<UserPreferencesRepository> { every { userPreferencesFlow } returns settings }),
  )
  private val page = Website("https://example.com/page")

  @Test
  fun incognitoOnWithHistoryOnRecordsNothing() = runTest {
    settings.value = UserPreferences(fullIncognitoMode = true, incognitoMode = false)

    repository.insert(page)

    assertThat(store.inserts).isEmpty()
  }

  @Test
  fun historyOffRecordsNothing() = runTest {
    settings.value = UserPreferences(fullIncognitoMode = false, incognitoMode = true)

    repository.insert(page)

    assertThat(store.inserts).isEmpty()
  }

  @Test
  fun historyOnAndIncognitoOffRecordsOneRow() = runTest {
    settings.value = UserPreferences(fullIncognitoMode = false, incognitoMode = false)

    repository.insert(page)

    assertThat(store.inserts.map { it.url }).containsExactly(page.url)
  }

  @Test
  fun aVisitAfterIncognitoIsTurnedOnIsNotRecorded() = runTest {
    repository.insert(page)
    settings.value = UserPreferences(fullIncognitoMode = true)

    repository.insert(Website("https://example.com/secret"))

    assertThat(store.inserts.map { it.url }).containsExactly(page.url)
  }

  private class RecordingStore : HistoryStore {
    val inserts = mutableListOf<Website>()

    override suspend fun get(website: Website): Website? = null

    override suspend fun insert(website: Website) {
      inserts += website
    }

    override suspend fun search(text: String): List<Website> = emptyList()
  }
}
