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

import android.app.Activity
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.Process
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.browsing.customtabs.CustomTabActivity
import arun.com.chromer.browsing.customtabs.CustomTabs
import arun.com.chromer.data.apps.AppRepository
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.di.hilt.ClockModule
import arun.com.chromer.util.TestClock
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import javax.inject.Inject
import kotlin.time.Clock

/**
 * A link from an app whose links open incognito has opened by the time the intercept screen is
 * done with it: the screen finishes its task right after, and a tab started later would be lost.
 */
@HiltAndroidTest
@UninstallModules(ClockModule::class)
class PerAppIncognitoLinkTest : LynketRobolectricSuite() {

  @BindValue
  @JvmField
  val clock: Clock = TestClock(NOW)

  @Inject
  lateinit var tabs: TabsManager

  @Inject
  lateinit var appRepository: AppRepository

  private val source = "com.example.source"
  private val link = "https://www.example.com/page"

  @Test
  fun theIncognitoTabOfTheLinkHasStartedWhenTheInterceptIsDone() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    // The open of the tab takes a moment, as on a phone: the check of the browser's ephemeral tabs
    // is slow here. Only the incognito open asks it.
    mockkObject(CustomTabs.Companion)
    every { CustomTabs.getCustomTabSupportingPackages(any()) } returns listOf(CHROME)
    every { CustomTabs.customTabPackage(any()) } returns CHROME
    every { CustomTabs.customTabPackageAmong(any(), any()) } returns CHROME
    every { CustomTabs.isEphemeralSupported(any(), any()) } answers {
      Thread.sleep(300)
      true
    }
    preferences.perAppSettings(true)
    shadowOf(application.getSystemService(AppOpsManager::class.java))
      .setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), application.packageName, AppOpsManager.MODE_ALLOWED)
    val usageStats = shadowOf(application.getSystemService(UsageStatsManager::class.java))
    usageStats.addEvent(source, NOW - 2_000, UsageEvents.Event.ACTIVITY_RESUMED)
    usageStats.addEvent(source, NOW - 400, UsageEvents.Event.ACTIVITY_PAUSED)
    runBlocking { appRepository.setPackageIncognito(source) }
    val intercept = Robolectric.buildActivity(Activity::class.java).create().get()
    val shadowApp = shadowOf(application)
    shadowApp.clearNextStartedActivities()

    // The intercept screen calls this from a coroutine and finishes its task as soon as it returns.
    // Here it runs off the main thread while the main looper turns (bounded), so a step on the main
    // thread can go on; what had started is read the moment the call returns.
    val call = CoroutineScope(Dispatchers.IO).async {
      tabs.processIncomingIntent(intercept, Intent(Intent.ACTION_VIEW, Uri.parse(link)))
      shadowApp.peekNextStartedActivity()
    }
    val deadline = System.currentTimeMillis() + 5_000
    while (!call.isCompleted && System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(1)
    }
    assertThat(call.isCompleted).isTrue()

    val started = runBlocking { call.await() }
    assertThat(started?.component?.className).isEqualTo(CustomTabActivity::class.java.name)
    assertThat(started?.dataString).isEqualTo(link)
    assertThat(started?.isMarkedIncognito()).isTrue()
  }

  @After
  fun unmock() = unmockkObject(CustomTabs.Companion)

  private companion object {
    const val CHROME = "com.android.chrome"
    const val NOW = 5_000_000L
  }
}
