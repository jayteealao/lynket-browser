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
import android.view.WindowManager
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.browsing.article.ArticleActivity
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.tabs.markIncognito
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/**
 * Below Android 13 an incognito page's window is secure, so Recents shows no picture of it; a
 * normal page's is not. From Android 13 the Recents screenshot is turned off instead (no Robolectric
 * shadow records it; the device check shows Recents), and the window stays open to screenshots.
 */
@HiltAndroidTest
class BrowsingActivityRecentsTest : LynketRobolectricSuite() {

  private val page = "http://127.0.0.1/article.html"

  @Before
  fun reset() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
  }

  private fun reader(incognito: Boolean): ArticleActivity {
    val intent = Intent(application, ArticleActivity::class.java).setData(Uri.parse(page))
    if (incognito) intent.markIncognito()
    return Robolectric.buildActivity(ArticleActivity::class.java, intent).setup().get()
  }

  private fun ArticleActivity.isSecure() =
    window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

  @Test
  @Config(sdk = [30])
  fun anIncognitoPageIsSecureBeforeAndroid13() {
    assertThat(reader(incognito = true).isSecure()).isTrue()
  }

  @Test
  @Config(sdk = [30])
  fun aNormalPageIsNotSecureBeforeAndroid13() {
    assertThat(reader(incognito = false).isSecure()).isFalse()
  }

  @Test
  @Config(sdk = [30])
  fun anyPageWhileIncognitoIsOnIsSecureBeforeAndroid13() {
    preferences.fullIncognitoMode(true)

    assertThat(reader(incognito = false).isSecure()).isTrue()
  }

  @Test
  fun anIncognitoPageFromAndroid13KeepsScreenshotsAllowed() {
    val reader = reader(incognito = true)

    assertThat(reader.isFinishing).isFalse()
    assertThat(reader.isSecure()).isFalse()
  }
}
