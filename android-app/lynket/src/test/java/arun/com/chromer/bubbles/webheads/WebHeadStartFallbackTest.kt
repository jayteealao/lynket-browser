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

package arun.com.chromer.bubbles.webheads

import android.os.Looper
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.R
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Privacy
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.data.preferences.BrowsingMode
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.After
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowToast
import arun.com.chromer.debug.FileDebugHooks
import arun.com.chromer.shared.Constants.EXTRA_KEY_INCOGNITO
import java.io.File
import javax.inject.Inject

/** When web heads cannot start, the link opens in a tab instead of being lost. */
@HiltAndroidTest
class WebHeadStartFallbackTest : LynketRobolectricSuite() {
  @Inject
  lateinit var tabs: TabsManager

  private val faultFile: File
    get() = FileDebugHooks.switchFile(application, FileDebugHooks.START_FAIL_FILE)

  @After
  fun removeFault() {
    faultFile.delete()
  }

  private fun webHeadsOn() {
    ShadowSettings.setCanDrawOverlays(true)
    preferences.browsingMode(BrowsingMode.WebHeads)
    preferences.aggressiveLoading(false)
  }

  @Test
  fun web_heads_start_the_service_normally() {
    webHeadsOn()
    tabs.openWebHeads(application, Website("https://a.example"), privacy = Privacy.Normal)

    val started = shadowOf(application).nextStartedService
    assertThat(started?.component?.className).isEqualTo(WebHeadService::class.java.name)
    assertThat(shadowOf(application).nextStartedActivity).isNull()
  }

  @Test
  fun app_wide_incognito_opens_the_bubble_as_incognito() {
    webHeadsOn()
    preferences.fullIncognitoMode(true)
    tabs.openWebHeads(application, Website("https://a.example"), privacy = Privacy.Normal)

    val started = shadowOf(application).nextStartedService
    assertThat(started?.getBooleanExtra(EXTRA_KEY_INCOGNITO, false)).isTrue()
  }

  @Test
  fun a_refused_start_opens_a_tab_with_a_message() {
    webHeadsOn()
    faultFile.parentFile!!.mkdirs()
    faultFile.createNewFile()

    tabs.openWebHeads(application, Website("https://a.example"), privacy = Privacy.Normal)
    shadowOf(Looper.getMainLooper()).idle()

    assertThat(shadowOf(application).nextStartedService).isNull()
    val tab = shadowOf(application).nextStartedActivity
    assertThat(tab).isNotNull()
    assertThat(tab.dataString).isEqualTo("https://a.example")
    assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo(application.getString(R.string.web_heads_start_failed))
  }

  @Test
  fun a_refused_start_from_slide_over_opens_a_tab_with_a_message() {
    ShadowSettings.setCanDrawOverlays(true)
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.aggressiveLoading(false)
    faultFile.parentFile!!.mkdirs()
    faultFile.createNewFile()

    tabs.openWebHeads(application, Website("https://a.example"), privacy = Privacy.Normal)
    shadowOf(Looper.getMainLooper()).idle()

    assertThat(shadowOf(application).nextStartedService).isNull()
    val tab = shadowOf(application).nextStartedActivity
    assertThat(tab).isNotNull()
    assertThat(tab.dataString).isEqualTo("https://a.example")
    assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo(application.getString(R.string.web_heads_start_failed))
  }

  @Test
  fun the_fault_switch_is_off_without_the_marker_file() {
    assertThat(FileDebugHooks().webHeadStartRefused(application)).isFalse()
  }
}
