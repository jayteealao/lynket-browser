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

package arun.com.chromer.browsing

import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.browser.customtabs.CustomTabsIntent
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.R
import arun.com.chromer.browsing.article.ArticleActivity
import arun.com.chromer.browsing.customtabs.bottombar.BottomBarReceiver
import arun.com.chromer.browsing.newtab.NewTabDialogActivity
import arun.com.chromer.browsing.optionspopup.ChromerOptionsActivity
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.shared.Constants
import arun.com.chromer.tabs.isMarkedIncognito
import arun.com.chromer.tabs.markIncognito
import arun.com.chromer.ui.browsing.OptionItem
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** New tab opened from a page's menu, bottom bar or options keeps the page's mode. */
@HiltAndroidTest
class NewTabIncognitoTest : LynketRobolectricSuite() {

  private val page = "http://127.0.0.1/article.html"

  @Before
  fun reset() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
  }

  /** The New tab screen that was started last, or null. */
  private fun newTabStarted(): Intent? {
    shadowOf(Looper.getMainLooper()).idle()
    val shadowApp = shadowOf(application)
    return generateSequence { shadowApp.nextStartedActivity }
      .lastOrNull { it.component?.className == NewTabDialogActivity::class.java.name }
  }

  private fun fromTheMenu(incognito: Boolean): Intent? {
    val intent = Intent(application, ArticleActivity::class.java).setData(Uri.parse(page))
    if (incognito) intent.markIncognito()
    val reader = Robolectric.buildActivity(ArticleActivity::class.java, intent).setup().get()
    shadowOf(application).clearNextStartedActivities()
    reader.menuDelegate.handleItemSelected(R.id.bottom_bar_open_in_new_tab)
    return newTabStarted()
  }

  private fun fromTheBottomBar(incognito: Boolean): Intent? {
    shadowOf(application).clearNextStartedActivities()
    BottomBarReceiver().onReceive(
      application,
      Intent(application, BottomBarReceiver::class.java)
        .setData(Uri.parse(page))
        .putExtra(Constants.EXTRA_KEY_INCOGNITO, incognito)
        .putExtra(CustomTabsIntent.EXTRA_REMOTEVIEWS_CLICKED_ID, R.id.bottom_bar_open_in_new_tab),
    )
    return newTabStarted()
  }

  private fun fromTheOptions(incognito: Boolean): Intent? {
    val intent = Intent(application, ChromerOptionsActivity::class.java)
      .putExtra(Constants.EXTRA_KEY_ORIGINAL_URL, page)
      .putExtra(Constants.EXTRA_KEY_INCOGNITO, incognito)
    // Created only: the pick needs no drawn sheet, and the sheet's window never idles here.
    val options = Robolectric.buildActivity(ChromerOptionsActivity::class.java, intent).create().get()
    shadowOf(application).clearNextStartedActivities()
    options.pick(OptionItem.NewTab, page)
    return newTabStarted()
  }

  @Test
  fun newTabFromTheMenuOfAnIncognitoPageIsIncognito() {
    assertThat(fromTheMenu(incognito = true)?.isMarkedIncognito()).isTrue()
    assertThat(fromTheMenu(incognito = false)?.isMarkedIncognito()).isFalse()
  }

  @Test
  fun newTabFromTheBottomBarOfAnIncognitoTabIsIncognito() {
    assertThat(fromTheBottomBar(incognito = true)?.isMarkedIncognito()).isTrue()
    assertThat(fromTheBottomBar(incognito = false)?.isMarkedIncognito()).isFalse()
  }

  @Test
  fun newTabFromTheOptionsOfAnIncognitoTabIsIncognito() {
    assertThat(fromTheOptions(incognito = true)?.isMarkedIncognito()).isTrue()
    assertThat(fromTheOptions(incognito = false)?.isMarkedIncognito()).isFalse()
  }
}
