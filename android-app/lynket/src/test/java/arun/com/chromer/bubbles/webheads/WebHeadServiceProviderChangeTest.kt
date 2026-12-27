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

import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsService
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.util.events.Event
import arun.com.chromer.util.events.EventBus
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowSettings
import javax.inject.Inject

/**
 * A browser chosen while web heads are open reaches the running service: its Custom Tab session
 * moves to the new browser, read through the real settings store at the moment of the event, and a
 * late callback of the old session cannot touch the new one.
 */
@HiltAndroidTest
class WebHeadServiceProviderChangeTest : LynketRobolectricSuite() {

  @Inject
  lateinit var eventBus: EventBus

  private val services = RunningWebHeadServices()

  @Before
  fun browsersInstalled() {
    // No endless ring animation on the paused looper.
    Settings.Global.putFloat(application.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    for (name in listOf(A, B)) {
      shadowOf(application.packageManager).installPackage(PackageInfo().apply { packageName = name })
    }
    // No browser service runs here: the bind is asked for and recorded, and no connection answers.
    shadowOf(application).declareActionUnbindable(CustomTabsService.ACTION_CUSTOM_TABS_CONNECTION)
    shadowOf(application).setUnbindServiceCallsOnServiceDisconnected(false)
  }

  @After
  fun endServices() = services.endAll()

  private fun idle() = shadowOf(Looper.getMainLooper()).idle()

  private fun serviceWithAHead(): ServiceController<WebHeadService> {
    ShadowSettings.setCanDrawOverlays(true)
    val controller = services.track(
      Robolectric.buildService(
        WebHeadService::class.java,
        Intent(application, WebHeadService::class.java).setData(Uri.parse("https://example.com/head")),
      ).create().startCommand(0, 1),
    )
    idle()
    return controller
  }

  /** The way the browser list stores a choice: one store edit, then the event. */
  private fun choose(browser: String) {
    runBlocking { userPreferencesRepository.setCustomTabPackage(browser) }
    eventBus.tryEmit(Event.SettingsEvent.ProviderChanged)
    idle()
  }

  @Test
  fun aBrowserChosenWhileHeadsAreOpenGetsTheSession() {
    runBlocking { userPreferencesRepository.setCustomTabPackage(A) }
    serviceWithAHead()
    val old = WebHeadService.heldTabManager!!
    assertThat(old.boundPackage).isEqualTo(A)
    val unboundBefore = shadowOf(application).unboundServiceConnections.size

    choose(B)

    val new = WebHeadService.heldTabManager!!
    assertThat(new).isNotSameInstanceAs(old)
    assertThat(new.boundPackage).isEqualTo(B)
    assertThat(shadowOf(application).unboundServiceConnections.size).isEqualTo(unboundBefore + 1)
  }

  @Test
  fun aLateCallbackOfTheOldSessionLeavesTheNewOneConnected() {
    runBlocking { userPreferencesRepository.setCustomTabPackage(A) }
    val service = serviceWithAHead().get()
    val old = WebHeadService.heldTabManager!!

    choose(B)
    val new = WebHeadService.heldTabManager!!
    assertThat(service.tabSessionConnected).isFalse()
    new.onServiceConnected(mockk<CustomTabsClient>(relaxed = true))
    assertThat(service.tabSessionConnected).isTrue()

    old.onServiceDisconnected()

    assertThat(service.tabSessionConnected).isTrue()
    assertThat(WebHeadService.heldTabManager).isSameInstanceAs(new)
  }

  @Test
  fun choosingTheSystemWebViewKeepsTheStoredBrowserForTheSession() {
    runBlocking { userPreferencesRepository.setCustomTabPackage(A) }
    serviceWithAHead()

    runBlocking { userPreferencesRepository.setUseWebView(true) }
    eventBus.tryEmit(Event.SettingsEvent.ProviderChanged)
    idle()

    assertThat(WebHeadService.heldTabManager!!.boundPackage).isEqualTo(A)
  }

  private companion object {
    const val A = "com.example.browser.a"
    const val B = "com.example.browser.b"
  }
}
