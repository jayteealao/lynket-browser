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

package arun.com.chromer.ui.settings

import android.app.Application
import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences as StoredValues
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.bubbles.system.BubbleGate
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.data.preferences.RecordingTree
import arun.com.chromer.data.preferences.TestStore
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.settings.Preferences
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.util.events.Event
import arun.com.chromer.util.events.EventBus
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import timber.log.Timber
import java.io.IOException

/**
 * A settings change that cannot be stored (a full disk) is caught: the app does not crash, the
 * failure is logged and reported once per change, and nothing that follows a stored change happens.
 * The app names of Browsing options are read as soon as the view model starts.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class SettingsViewModelWritesTest {

  private val context: Application get() = ApplicationProvider.getApplicationContext()
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val collectors = CoroutineScope(Dispatchers.Unconfined)
  private val tree = RecordingTree()
  private val eventBus = EventBus()

  /** A store that reads as empty and refuses every write, as a full disk does. */
  private val fullDisk = object : DataStore<StoredValues> {
    override val data: Flow<StoredValues> = flowOf(emptyPreferences())
    override suspend fun updateData(transform: suspend (t: StoredValues) -> StoredValues): StoredValues =
      throw IOException("No space left on device")
  }

  @Before
  fun plantTree() = Timber.plant(tree)

  @After
  fun tearDown() {
    Timber.uproot(tree)
    collectors.cancel()
    scope.cancel()
  }

  private fun viewModel(store: DataStore<StoredValues>): SettingsViewModel {
    val repository = UserPreferencesRepository(store, scope)
    return SettingsViewModel(context, repository, Preferences(context, repository, scope), mockk<TabsManager>(relaxed = true), eventBus, BubbleGate(context))
  }

  private fun <T> collect(flow: Flow<T>): List<T> {
    val items = mutableListOf<T>()
    collectors.launch(start = CoroutineStart.UNDISPATCHED) { flow.collect { items += it } }
    return items
  }

  /** Store writes run on an IO thread and resume on the main looper, so the looper runs between checks. */
  private fun idleUntil(condition: () -> Boolean) {
    repeat(500) {
      shadowOf(Looper.getMainLooper()).idle()
      if (condition()) return
      Thread.sleep(10)
    }
    shadowOf(Looper.getMainLooper()).idle()
  }

  @Test
  fun aChangeThatCannotBeStoredIsReportedAndDoesNotCrash() {
    val viewModel = viewModel(fullDisk)
    val failures = collect(viewModel.writeFailures)

    viewModel.set(SettingsKeyTable.MERGE_TABS, false, canReadUsageStats = true)
    idleUntil { failures.size >= 1 }
    viewModel.chooseMode(BrowsingMode.SlideOver, overlayGranted = true, notificationsAllowed = true)
    idleUntil { failures.size >= 2 }

    assertThat(failures).hasSize(2)
    assertThat(tree.errors.count { it == "Settings could not be saved" }).isEqualTo(2)
    assertThat(tree.throwables.filterIsInstance<IOException>()).hasSize(2)
  }

  @Test
  fun aWebHeadColourThatCannotBeStoredIsNotSentToTheHeadsAndConfirmsNothing() {
    val viewModel = viewModel(fullDisk)
    val failures = collect(viewModel.writeFailures)
    val events = collect(eventBus.observe<Event.WebHeadEvent>())
    var saved = false

    viewModel.set(SettingsKeyTable.WEB_HEADS_COLOR, 0xFF00C853.toInt(), canReadUsageStats = true) { saved = true }
    idleUntil { failures.isNotEmpty() }

    assertThat(failures).hasSize(1)
    assertThat(events).isEmpty()
    assertThat(saved).isFalse()
  }

  @Test
  fun aStoredChangeConfirmsItselfAndSendsTheColourToTheHeads() {
    val viewModel = viewModel(TestStore().dataStore)
    val failures = collect(viewModel.writeFailures)
    val events = collect(eventBus.observe<Event.WebHeadEvent>())
    var saved = false

    viewModel.set(SettingsKeyTable.WEB_HEADS_COLOR, 0xFF00C853.toInt(), canReadUsageStats = true) { saved = true }
    idleUntil { saved && events.isNotEmpty() }

    assertThat(saved).isTrue()
    assertThat(events).containsExactly(Event.WebHeadEvent.ColourChanged(0xFF00C853.toInt()))
    assertThat(failures).isEmpty()
  }

  @Test
  fun appNamesAreReadAtOnceWithoutWaitingForAResume() {
    val viewModel = viewModel(TestStore().dataStore)

    // Not read yet: the screen shows the names as loading, not as missing.
    assertThat(viewModel.appLabels.value).isNull()

    idleUntil { viewModel.appLabels.value != null }
    assertThat(viewModel.appLabels.value).isNotNull()
  }
}
