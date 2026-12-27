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

package arun.com.chromer.data

import arun.com.chromer.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one rule for what a read or a visit may store: nothing while incognito is on, by the tile or
 * by the History screen, and no history row while the History switch is off. The preference is read
 * at each write, so a read that started just before the switch stores nothing after it.
 */
@Singleton
class StoreGuard @Inject constructor(
  private val preferencesRepository: UserPreferencesRepository,
) {

  /** True while incognito is on: then no read stores anything, also one from a normal page. */
  suspend fun incognitoOn(): Boolean = preferencesRepository.userPreferencesFlow.first().fullIncognitoMode

  /** True when no visit may be recorded: the History switch is off (stored as incognito_mode_pref) or incognito is on. */
  suspend fun recordsNoHistory(): Boolean =
    preferencesRepository.userPreferencesFlow.first().let { it.incognitoMode || it.fullIncognitoMode }
}

/**
 * Counts the clears of a store. A read takes [begin] when it starts and writes only while
 * [isCurrent] says no clear came since, so a read that started before a clear stores nothing after it.
 */
class WriteGeneration {
  private val generation = AtomicInteger()

  fun begin(): Int = generation.get()

  fun isCurrent(startedIn: Int): Boolean = generation.get() == startedIn

  fun invalidate() {
    generation.incrementAndGet()
  }
}
