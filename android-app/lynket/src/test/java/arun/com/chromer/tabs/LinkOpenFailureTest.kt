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

package arun.com.chromer.tabs

import android.content.ContextWrapper
import android.content.Intent
import android.os.Looper
import android.os.TransactionTooLargeException
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.R
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.After
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import java.util.Collections
import javax.inject.Inject

/**
 * A link Android refuses to open (here an address too large to pass to the tab) shows a message;
 * the app does not crash.
 */
@HiltAndroidTest
class LinkOpenFailureTest : LynketRobolectricSuite() {

  @Inject
  lateinit var tabs: TabsManager

  private val uncaught: MutableList<Throwable> = Collections.synchronizedList(mutableListOf())
  private val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

  @After
  fun restoreHandler() {
    Thread.setDefaultUncaughtExceptionHandler(previousHandler)
  }

  /** A context whose every activity start fails as Android fails a too large intent. */
  private fun refusingContext() = object : ContextWrapper(application) {
    var tries = 0
    override fun startActivity(intent: Intent?) {
      tries++
      throw RuntimeException("Failure from system", TransactionTooLargeException("data parcel size 600000 bytes"))
    }
  }

  @Test
  fun aLinkAndroidRefusesShowsAMessageAndNothingCrashes() {
    Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.useWebView(true)
    val context = refusingContext()
    // A search whose text is long: the shared text is passed on unchanged.
    val huge = "https://www.google.com/search?q=" + "a".repeat(300_000)

    tabs.openUrl(context, Website(huge), fromApp = false, privacy = Privacy.Normal)

    val deadline = System.currentTimeMillis() + 5_000
    while (ShadowToast.getTextOfLatestToast() == null && System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(10)
    }
    assertThat(context.tries).isEqualTo(1)
    assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo(application.getString(R.string.link_open_failed))
    assertThat(uncaught).isEmpty()
  }
}
