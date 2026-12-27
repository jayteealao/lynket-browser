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
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.MotionDurationScale
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.bubbles.webheads.motion.WebHeadMotion
import arun.com.chromer.bubbles.webheads.ui.context.WebHeadContextActivity
import arun.com.chromer.browsing.customtabs.CustomTabManager
import arun.com.chromer.browsing.webview.WebViewActivity
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.settings.Preferences
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowSettings
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * The web head service around the motion of its heads: the stop after the last head, the head
 * size, the animator scale, its release at the end and the actions a screen reader sends.
 */
@HiltAndroidTest
class WebHeadServiceMotionTest : LynketRobolectricSuite() {

  /**
   * Animations off before any service is built: a loading head's turning ring is an endless
   * animation, and on Robolectric's paused looper each of its frames moves the clock, so one idle
   * would run to the end of the page state limit. Only the scale case turns them on.
   */
  @Before
  fun animationsOff() {
    setAnimatorScale(0f)
  }

  private fun setAnimatorScale(scale: Float) {
    Settings.Global.putFloat(application.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
  }

  private val scaleUri get() = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)

  private fun intentFor(url: String) = Intent(application, WebHeadService::class.java).setData(Uri.parse(url))

  /** The services of this case, ended after it so nothing of them resumes in the next case. */
  private val services = RunningWebHeadServices()

  @After
  fun endServices() = services.endAll()

  /** A started service with one head per link, started with ids 1, 2, ... */
  private fun serviceWith(vararg urls: String): ServiceController<WebHeadService> {
    ShadowSettings.setCanDrawOverlays(true)
    val controller = services.track(
      Robolectric.buildService(WebHeadService::class.java, intentFor(urls.first()))
        .create()
        .startCommand(0, 1),
    )
    urls.drop(1).forEachIndexed { i, url -> controller.withIntent(intentFor(url)).startCommand(0, i + 2) }
    idle()
    return controller
  }

  private fun idle() = shadowOf(Looper.getMainLooper()).idle()

  private fun WebHeadService.head(url: String) = controller!![url]!!

  /**
   * Lets the trash's exit run: its wait is in real time (the overlay's dispatcher has no clock of
   * its own), then it comes back to the main looper. A probe with the same wait, launched on the
   * same scope after the exit began, runs after the exit's end; this waits for it (5 s at most)
   * and fails when it never ran, so a case cannot pass because the exit never happened.
   */
  private fun runTheTrashExit(service: WebHeadService) {
    val probeRan = AtomicBoolean(false)
    service.motionScope!!.launch {
      delay(WebHeadMotion.TRASH_EXIT_MS)
      probeRan.set(true)
    }
    val deadline = System.currentTimeMillis() + 5_000
    while (System.currentTimeMillis() < deadline && !probeRan.get()) {
      Thread.sleep(20)
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
    }
    assertWithMessage("the trash's exit ran").that(probeRan.get()).isTrue()
  }

  @Test
  fun a_link_sent_while_the_last_head_closes_keeps_its_head_and_the_service() {
    val controller = serviceWith(A)
    val service = controller.get()

    service.controller!!.close(A)
    // The link arrives before the trash has scaled out.
    controller.withIntent(intentFor(B)).startCommand(0, 2)
    runTheTrashExit(service)

    assertThat(shadowOf(service).isStoppedBySelf).isFalse()
    assertThat(service.controller!!.all.map { it.url }).containsExactly(B)
  }

  @Test
  fun the_last_head_closed_with_no_link_after_it_stops_the_service_for_its_last_start() {
    val controller = serviceWith(A, B)
    val service = controller.get()

    service.controller!!.close(A)
    service.controller!!.close(B)
    runTheTrashExit(service)

    assertThat(shadowOf(service).isStoppedBySelf).isTrue()
    assertThat(shadowOf(service).stopSelfResultId).isEqualTo(2)
  }

  @Test
  fun a_size_change_while_heads_are_open_keeps_one_size_for_every_head() {
    val controller = serviceWith(A)
    val service = controller.get()
    val startSize = service.headDp
    val small = if (startSize == WebHeadMotion.SMALL_HEAD_DP) 1 else 2

    runBlocking { userPreferencesRepository.setValue(Preferences.WEB_HEAD_SIZE, small) }
    controller.withIntent(intentFor(B)).startCommand(0, 2)
    idle()

    assertThat(service.headDp).isEqualTo(startSize)
    val windowPx = service.controller!!.headWindowPx
    val widths = service.overlayWindows.dropLast(1).map { it.view.width }
    assertThat(widths).hasSize(2)
    widths.forEach { assertThat(abs(it - windowPx)).isAtMost(1) }
  }

  @Test
  fun remove_animations_turned_on_applies_to_the_next_motion_and_the_watch_ends_with_the_service() {
    setAnimatorScale(1f)
    val controller = serviceWith(A)
    val service = controller.get()
    fun scale() = service.motionScope!!.coroutineContext[MotionDurationScale]!!.scaleFactor
    assertThat(scale()).isEqualTo(1f)

    setAnimatorScale(0f)
    application.contentResolver.notifyChange(scaleUri, null)
    idle()

    assertThat(scale()).isEqualTo(0f)
    assertThat(shadowOf(application.contentResolver).getContentObservers(scaleUri)).isNotEmpty()
    services.destroy(controller)
    assertThat(shadowOf(application.contentResolver).getContentObservers(scaleUri)).isEmpty()
  }

  @Test
  fun an_ended_service_is_not_held_by_the_tab_manager() {
    val controller = serviceWith(A)
    assertThat(WebHeadService.heldTabManager).isNotNull()

    services.destroy(controller)

    assertThat(WebHeadService.heldTabManager).isNull()
  }

  @Test
  fun the_tab_session_passes_navigations_on_only_until_the_callbacks_are_cleared() {
    val manager = CustomTabManager()
    val events = mutableListOf<Int>()
    manager.setNavigationCallback(object : CustomTabManager.NavigationCallback() {
      override fun onNavigationEvent(navigationEvent: Int, extras: Bundle?) {
        events += navigationEvent
      }
    })

    manager.sessionCallback.onNavigationEvent(1, null)
    manager.clearCallbacks()
    manager.sessionCallback.onNavigationEvent(2, null)

    assertThat(events).containsExactly(1)
  }

  @Test
  fun a_screen_reader_opens_the_page_of_a_head_behind_the_front_one() {
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.useWebView(true)
    val service = serviceWith(A, B, C).get()

    service.onOpen(service.head(B))

    assertThat(nextStarted(WebViewActivity::class.java.name).dataString).isEqualTo(B)
  }

  @Test
  fun a_screen_reader_shows_the_list_from_the_oldest_head() {
    val service = serviceWith(A, B, C).get()

    service.onShowList(service.head(A))

    assertThat(nextStarted(WebHeadContextActivity::class.java.name).component?.className)
      .isEqualTo(WebHeadContextActivity::class.java.name)
  }

  /** The next activity of [className] the service started (a page opens from a background coroutine; bounded wait). */
  private fun nextStarted(className: String): Intent {
    val shadowApp = shadowOf(application)
    val deadline = System.currentTimeMillis() + 5_000
    while (System.currentTimeMillis() < deadline) {
      idle()
      generateSequence { shadowApp.nextStartedActivity }
        .firstOrNull { it.component?.className == className }
        ?.let { return it }
      Thread.sleep(10)
    }
    throw AssertionError("No $className started")
  }

  private companion object {
    const val A = "https://a.example"
    const val B = "https://b.example"
    const val C = "https://c.example"
  }
}
