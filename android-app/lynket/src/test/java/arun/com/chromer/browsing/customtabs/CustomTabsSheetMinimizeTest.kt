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

package arun.com.chromer.browsing.customtabs

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInfo
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.browser.customtabs.CustomTabsIntent
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.R
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/**
 * A tab opened as a sheet closes as soon as the app behind it takes the focus, so Minimize does
 * nothing there: it is absent from the menu and the bottom bar. Without the sheet it stays.
 */
@HiltAndroidTest
class CustomTabsSheetMinimizeTest : LynketRobolectricSuite() {

  private val url = "https://example.com/page"
  private val provider = "com.android.chrome"
  private lateinit var activity: Activity

  @Before
  fun installProviderAndOpenAnActivity() {
    clearPreferences()
    shadowOf(application.packageManager).installPackage(PackageInfo().apply { packageName = provider })
    preferences.customTabPackage(provider)
    preferences.browsingMode(BrowsingMode.SlideOver)
    activity = Robolectric.buildActivity(Activity::class.java).setup().get()
  }

  private fun intent(): Intent = CustomTabs(activity).forUrl(url, Privacy.Normal).buildIntent().intent

  @Suppress("DEPRECATION") // sdlc-debt: the typed getParcelableArrayList needs API 33; the test reads the extras the browser reads
  private fun menuTitles(intent: Intent): List<String?> =
    intent.getParcelableArrayListExtra<Bundle>(CustomTabsIntent.EXTRA_MENU_ITEMS).orEmpty()
      .map { it.getString(CustomTabsIntent.KEY_MENU_ITEM_TITLE) }

  @Suppress("DEPRECATION") // sdlc-debt: the typed getParcelableExtra needs API 33; the test reads the extras the browser reads
  private fun appliedBar(intent: Intent): View =
    intent.getParcelableExtra<RemoteViews>(CustomTabsIntent.EXTRA_REMOTEVIEWS)!!.apply(application, FrameLayout(application))

  private val minimize get() = application.getString(R.string.minimize)

  @Test
  fun aSheetWithoutTheBarHasNoMinimizeInItsMenu() {
    preferences.customTabSheet(true)
    preferences.bottomBar(false)

    assertThat(menuTitles(intent())).doesNotContain(minimize)
  }

  @Test
  fun aSheetWithTheBarHidesMinimizeThere() {
    preferences.customTabSheet(true)
    preferences.bottomBar(true)

    val intent = intent()

    val ids = intent.getIntArrayExtra(CustomTabsIntent.EXTRA_REMOTEVIEWS_VIEW_IDS)!!.toList()
    assertThat(ids).doesNotContain(R.id.bottom_bar_minimize_tab)
    assertThat(ids).hasSize(4)
    assertThat(appliedBar(intent).findViewById<View>(R.id.bottom_bar_minimize_tab).visibility).isEqualTo(View.GONE)
    assertThat(menuTitles(intent)).doesNotContain(minimize)
  }

  @Test
  fun withoutTheSheetMinimizeIsInTheMenu() {
    preferences.bottomBar(false)

    assertThat(menuTitles(intent())).contains(minimize)
  }

  @Test
  fun withoutTheSheetMinimizeIsInTheBar() {
    preferences.bottomBar(true)

    val intent = intent()

    val ids = intent.getIntArrayExtra(CustomTabsIntent.EXTRA_REMOTEVIEWS_VIEW_IDS)!!.toList()
    assertThat(ids).contains(R.id.bottom_bar_minimize_tab)
    assertThat(ids).hasSize(5)
    assertThat(appliedBar(intent).findViewById<View>(R.id.bottom_bar_minimize_tab).visibility).isEqualTo(View.VISIBLE)
  }
}
