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

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Looper
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.browsing.backgroundloading.BackgroundLoadingStrategy
import arun.com.chromer.browsing.backgroundloading.BackgroundLoadingStrategyFactory
import arun.com.chromer.browsing.webview.WebViewActivity
import arun.com.chromer.bubbles.system.BubbleGate
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Constants.EXTRA_KEY_PRELOAD_TOKEN
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAppTask
import org.robolectric.shadows.ShadowSettings
import javax.inject.Inject

/**
 * Web heads with aggressive loading: the page loads in a tab behind the head, and only that tab
 * carries the preload's token. When an open tab of the page comes forward instead, nothing started,
 * so the preload is cancelled and a tab the person opens later is never sent to the back.
 */
@HiltAndroidTest
class PreloadTokenTabsTest : LynketRobolectricSuite() {

  @Inject
  lateinit var tabs: TabsManager

  @BindValue
  @JvmField
  val bubbleGate: BubbleGate = mockk(relaxed = true)

  @BindValue
  @JvmField
  val backgroundLoading: BackgroundLoadingStrategyFactory = mockk(relaxed = true)

  private val webViewLoading: BackgroundLoadingStrategy = mockk(relaxed = true)

  private val url = "https://www.example.com/preload"

  @Before
  fun webHeadsWithAggressiveLoading() {
    ShadowSettings.setCanDrawOverlays(true)
    every { bubbleGate.refusal(any()) } returns null
    every { backgroundLoading[any()] } returns webViewLoading
    every { webViewLoading.prepare(any(), any()) } returns TOKEN
    clearPreferences()
    preferences.browsingMode(BrowsingMode.WebHeads)
    preferences.aggressiveLoading(true)
    preferences.mergeTabs(true)
    preferences.useWebView(true)
    shadowOf(application).clearNextStartedActivities()
  }

  private fun idle() = shadowOf(Looper.getMainLooper()).idle()

  @Test
  fun theTabStartedBehindTheHeadCarriesTheToken() {
    tabs.openWebHeads(application, Website(url), privacy = Privacy.Normal)
    idle()

    val tab = shadowOf(application).nextStartedActivity
    assertThat(tab.component?.className).isEqualTo(WebViewActivity::class.java.name)
    assertThat(tab.getStringExtra(EXTRA_KEY_PRELOAD_TOKEN)).isEqualTo(TOKEN)
    verify(exactly = 0) { webViewLoading.cancel(any()) }
  }

  @Test
  fun anOpenTabOfThePageComesForwardAndThePreloadIsCancelled() {
    val open = ShadowAppTask.newInstance().also { task ->
      shadowOf(task).setTaskInfo(
        ActivityManager.RecentTaskInfo().apply {
          taskId = 61
          baseIntent = Intent(application, WebViewActivity::class.java).setData(Uri.parse(url))
        }
      )
    }
    shadowOf(application.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(open))

    tabs.openWebHeads(application, Website(url), privacy = Privacy.Normal)
    idle()

    assertThat(shadowOf(open).hasMovedToFront()).isTrue()
    assertThat(shadowOf(application).nextStartedActivity).isNull()
    verify(exactly = 1) { webViewLoading.cancel(TOKEN) }
  }

  private companion object {
    const val TOKEN = "preload-token"
  }
}
