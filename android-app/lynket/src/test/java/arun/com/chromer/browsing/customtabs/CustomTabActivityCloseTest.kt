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
import android.net.Uri
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.data.preferences.BrowsingMode
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/**
 * Closing a full-screen Custom Tab: the hand-off activity behind it is see-through, so the
 * provider's exit animation reveals the app the link came from, and it leaves with no animation of
 * its own, so the close is one motion with no dark screen between.
 */
@HiltAndroidTest
class CustomTabActivityCloseTest : LynketRobolectricSuite() {

  private val provider = "com.android.chrome"

  @Before
  fun installProvider() {
    clearPreferences()
    shadowOf(application.packageManager).installPackage(PackageInfo().apply { packageName = provider })
    preferences.customTabPackage(provider)
    preferences.browsingMode(BrowsingMode.SlideOver)
  }

  private fun open() = Robolectric.buildActivity(
    CustomTabActivity::class.java,
    Intent(application, CustomTabActivity::class.java).setData(Uri.parse("https://example.com/page")),
  ).setup()

  @Test
  fun theReturnFromTheTabLeavesWithNoAnimation() {
    val controller = open()
    controller.pause()
    controller.resume()

    assertThat(controller.get().isFinishing).isTrue()
    val close = shadowOf(controller.get()).getOverriddenActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE)
    assertThat(close).isNotNull()
    assertThat(close!!.enterAnim).isEqualTo(0)
    assertThat(close.exitAnim).isEqualTo(0)
  }

  @Test
  fun theWindowBehindTheTabIsSeeThrough() {
    val activity = open().get()
    val attrs = activity.theme.obtainStyledAttributes(intArrayOf(android.R.attr.windowIsTranslucent, android.R.attr.backgroundDimEnabled))
    try {
      assertThat(attrs.getBoolean(0, false)).isTrue()
      assertThat(attrs.getBoolean(1, true)).isFalse()
    } finally {
      attrs.recycle()
    }
  }
}
