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

package arun.com.chromer.browsing.amp

import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.browsing.customtabs.CustomTabActivity
import arun.com.chromer.data.history.HistoryRepository
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.tabs.markIncognito
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import javax.inject.Inject

/**
 * With AMP mode on, one link records one visit: the one of the tab that opens after the AMP
 * lookup. The lookup screen records none, in normal mode and in incognito.
 */
@HiltAndroidTest
class AmpResolverVisitTest : LynketRobolectricSuite() {

  @Inject
  lateinit var historyRepository: HistoryRepository

  // Nothing answers on port 9: the lookup fails fast, and a recording read still stores the visit.
  private val page = "http://127.0.0.1:9/page"

  @Before
  fun reset() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.ampMode(true)
    preferences.useWebView(true)
  }

  /** Opens the lookup screen for [page] and waits (bounded) until its lookup has ended. */
  private fun lookUp(incognito: Boolean) {
    val intent = Intent(application, AmpResolverActivity::class.java).setData(Uri.parse(page))
    if (incognito) intent.markIncognito()
    val screen = Robolectric.buildActivity(AmpResolverActivity::class.java, intent).setup().get()
    // The screen's own view model: the same instance, from the same store and key.
    val lookup = ViewModelProvider(screen.viewModelStore, screen.defaultViewModelProviderFactory, screen.defaultViewModelCreationExtras)[
      AmpResolverViewModel::class.java
    ]
    val deadline = System.currentTimeMillis() + 10_000
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      val state = lookup.state.value
      if (state != null && state !is AmpState.Loading) break
      Thread.sleep(10)
    }
    assertThat(lookup.state.value).isNotInstanceOf(AmpState.Loading::class.java)
    // The screen's own page details read runs beside the lookup: give it the same time to land.
    settle(500)
  }

  private fun settle(ms: Long) {
    val end = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < end) {
      shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(10)
    }
  }

  private fun visit(): Website? = runBlocking { historyRepository.get(Website(page)) }

  @Test
  fun theLookupScreenRecordsNoVisitInNormalMode() {
    lookUp(incognito = false)

    assertThat(visit()).isNull()
  }

  @Test
  fun theLookupScreenRecordsNoVisitInIncognito() {
    lookUp(incognito = true)

    assertThat(visit()).isNull()
  }

  @Test
  fun theTabThatOpensAfterTheLookupRecordsTheOneVisit() {
    lookUp(incognito = false)

    Robolectric.buildActivity(
      CustomTabActivity::class.java,
      Intent(application, CustomTabActivity::class.java).setData(Uri.parse(page)),
    ).setup()
    val deadline = System.currentTimeMillis() + 10_000
    while (visit() == null && System.currentTimeMillis() < deadline) settle(50)
    settle(300)

    val row = visit()
    assertThat(row).isNotNull()
    assertThat(row!!.count).isEqualTo(1)
  }
}
