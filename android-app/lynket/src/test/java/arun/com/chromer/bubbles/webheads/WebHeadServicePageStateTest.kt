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
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import android.util.Pair
import androidx.browser.customtabs.CustomTabsCallback
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.bubbles.webheads.motion.PAGE_STATE_LIMIT_MS
import arun.com.chromer.bubbles.webheads.motion.PageState
import arun.com.chromer.data.website.WebsiteLookup
import arun.com.chromer.data.website.WebsiteRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Constants.EXTRA_KEY_INCOGNITO
import arun.com.chromer.shared.Constants.NO_COLOR
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowSettings
import java.time.Duration

/** Each head's page state through the real service: loading on open, then the first signal or the limit. */
@HiltAndroidTest
class WebHeadServicePageStateTest : LynketRobolectricSuite() {

  /**
   * Animations off (reduced motion) before any service is built. The front loading head's turning
   * ring is an endless animation; on Robolectric's paused main looper each of its frames moves the
   * clock, so the first idle() would run on to the 30 s page state limit and turn every new head
   * unknown. A class that ran earlier in the same test JVM hid this by leaving the scale at 0.
   */
  @Before
  fun animationsOff() {
    Settings.Global.putFloat(application.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
  }

  /** One lookup per address; a test emits into it to finish the site details fetch. */
  private val lookups = HashMap<String, MutableSharedFlow<WebsiteLookup>>()

  private val repository = mockk<WebsiteRepository>(relaxed = true) {
    every { lookUpWebsite(any(), any()) } answers { lookupOf(firstArg()) }
    every { fetchWebsite(any(), any()) } answers { fetchOf(firstArg()) }
    // A real icon: a mock drawable throws when the service draws it, and the service then marks the
    // head's page as failed, racing the cases that expect it to keep loading.
    every { getWebsiteRoundIconAndColor(any(), any()) } answers {
      Pair.create<Drawable, Int>(BitmapDrawable(application.resources, Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)), NO_COLOR)
    }
  }

  @Synchronized
  private fun lookupOf(url: String) = lookups.getOrPut(url) { MutableSharedFlow(replay = 1) }

  /** The network read of a head whose site was already known. */
  private val fetches = HashMap<String, MutableSharedFlow<WebsiteLookup>>()

  @Synchronized
  private fun fetchOf(url: String) = fetches.getOrPut(url) { MutableSharedFlow(replay = 1) }

  private fun intentFor(url: String) = Intent(application, WebHeadService::class.java).setData(Uri.parse(url))

  /** The services of a case, ended after it so nothing of them resumes in the next case. */
  private val services = RunningWebHeadServices()

  @After
  fun endServices() = services.endAll()

  /** A started service with one head per link, reading site details from [repository]. */
  private fun serviceWith(vararg urls: String): ServiceController<WebHeadService> {
    ShadowSettings.setCanDrawOverlays(true)
    val controller = services.track(Robolectric.buildService(WebHeadService::class.java, intentFor(urls.first())).create())
    controller.get().websiteRepository = repository
    controller.startCommand(0, 1)
    urls.drop(1).forEachIndexed { i, url -> controller.withIntent(intentFor(url)).startCommand(0, i + 2) }
    idle()
    return controller
  }

  private fun idle() = shadowOf(Looper.getMainLooper()).idle()

  private fun WebHeadService.head(url: String) = controller!![url]!!

  private fun finishLookup(url: String, fetchFailed: Boolean) {
    lookupOf(url).tryEmit(WebsiteLookup(Website(url).apply { title = "Page" }, fetchFailed))
  }

  /** The lookup is collected off the main thread and comes back to it; wait for that hop. */
  private fun awaitState(service: WebHeadService, url: String, expected: PageState) {
    val deadline = System.currentTimeMillis() + 5_000
    while (service.head(url).pageState != expected && System.currentTimeMillis() < deadline) {
      Thread.sleep(10)
      idle()
    }
    assertThat(service.head(url).pageState).isEqualTo(expected)
  }

  @Test
  fun a_known_site_shows_its_details_but_loads_until_the_network_read_ends() {
    val service = serviceWith(A).get()

    lookupOf(A).tryEmit(WebsiteLookup(Website(A).apply { title = "Known" }, fetchFailed = false, fromNetwork = false))
    Thread.sleep(200)
    idle()
    assertThat(service.head(A).pageState).isEqualTo(PageState.Loading)

    fetchOf(A).tryEmit(WebsiteLookup(Website(A), fetchFailed = false))
    awaitState(service, A, PageState.Loaded)
  }

  @Test
  fun a_known_site_whose_page_cannot_be_read_turns_failed() {
    val service = serviceWith(A).get()

    lookupOf(A).tryEmit(WebsiteLookup(Website(A).apply { title = "Known" }, fetchFailed = false, fromNetwork = false))
    fetchOf(A).tryEmit(WebsiteLookup(Website(A), fetchFailed = true))

    awaitState(service, A, PageState.Failed)
  }

  @Test
  fun a_new_head_is_loading() {
    val service = serviceWith(A).get()

    assertThat(service.head(A).pageState).isEqualTo(PageState.Loading)
  }

  @Test
  fun the_site_details_lookup_turns_the_head_loaded() {
    val service = serviceWith(A).get()

    finishLookup(A, fetchFailed = false)

    awaitState(service, A, PageState.Loaded)
  }

  @Test
  fun a_finished_navigation_of_the_opened_head_turns_it_loaded() {
    val service = serviceWith(A).get()

    service.onHeadClick(service.head(A))
    idle()
    service.onTabNavigation(CustomTabsCallback.NAVIGATION_FINISHED)

    assertThat(service.head(A).pageState).isEqualTo(PageState.Loaded)
  }

  @Test
  fun a_failed_site_details_fetch_turns_the_head_failed() {
    val service = serviceWith(A).get()

    finishLookup(A, fetchFailed = true)

    awaitState(service, A, PageState.Failed)
  }

  @Test
  fun a_failed_navigation_of_the_opened_head_turns_it_failed() {
    val service = serviceWith(A).get()

    service.onHeadClick(service.head(A))
    idle()
    service.onTabNavigation(CustomTabsCallback.NAVIGATION_FAILED)

    assertThat(service.head(A).pageState).isEqualTo(PageState.Failed)
  }

  @Test
  fun other_navigation_events_change_nothing() {
    val service = serviceWith(A).get()

    service.onHeadClick(service.head(A))
    idle()
    listOf(
      CustomTabsCallback.NAVIGATION_STARTED,
      CustomTabsCallback.NAVIGATION_ABORTED,
      CustomTabsCallback.TAB_SHOWN,
      CustomTabsCallback.TAB_HIDDEN,
    ).forEach(service::onTabNavigation)

    assertThat(service.head(A).pageState).isEqualTo(PageState.Loading)
  }

  @Test
  fun with_no_signal_the_head_turns_unknown_at_the_limit() {
    val service = serviceWith(A).get()

    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAGE_STATE_LIMIT_MS - 1_000))
    assertThat(service.head(A).pageState).isEqualTo(PageState.Loading)

    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_000))
    assertThat(service.head(A).pageState).isEqualTo(PageState.Unknown)
  }

  @Test
  fun of_two_heads_only_the_one_whose_lookup_ends_turns_loaded() {
    val service = serviceWith(A, B).get()

    finishLookup(B, fetchFailed = false)

    awaitState(service, B, PageState.Loaded)
    assertThat(service.head(A).pageState).isEqualTo(PageState.Loading)
  }

  @Test
  fun a_closed_heads_late_lookup_changes_no_other_head() {
    val service = serviceWith(A, B).get()
    service.onClose(service.head(A))
    idle()
    assertThat(service.controller!![A]).isNull()

    finishLookup(A, fetchFailed = false)
    Thread.sleep(200)
    idle()

    assertThat(service.head(B).pageState).isEqualTo(PageState.Loading)
  }

  @Test
  fun an_incognito_head_asks_for_its_icon_in_memory_only_and_a_normal_head_does_not() {
    ShadowSettings.setCanDrawOverlays(true)
    val controller = services.track(
      Robolectric.buildService(
        WebHeadService::class.java,
        intentFor(A).putExtra(EXTRA_KEY_INCOGNITO, true),
      ).create(),
    )
    controller.get().websiteRepository = repository
    controller.startCommand(0, 1)
    controller.withIntent(intentFor(B)).startCommand(0, 2)
    idle()

    finishLookup(A, fetchFailed = false)
    finishLookup(B, fetchFailed = false)
    idle()

    // The lookups come back through the main thread, so it is idled while the icon reads are awaited.
    val bothAsked = {
      runCatching {
        verify { repository.getWebsiteRoundIconAndColor(match { it.url == A }, Privacy.Incognito) }
        verify { repository.getWebsiteRoundIconAndColor(match { it.url == B }, Privacy.Normal) }
      }.isSuccess
    }
    val deadline = System.currentTimeMillis() + 5_000
    while (!bothAsked() && System.currentTimeMillis() < deadline) {
      Thread.sleep(10)
      idle()
    }
    verify { repository.getWebsiteRoundIconAndColor(match { it.url == A }, Privacy.Incognito) }
    verify { repository.getWebsiteRoundIconAndColor(match { it.url == B }, Privacy.Normal) }
    verify(exactly = 0) { repository.getWebsiteRoundIconAndColor(match { it.url == A }, Privacy.Normal) }
  }

  // The icon and the colour are looks: they say nothing of the page. For a site already known they
  // are read before the page is, so their failure would come first and name the page's state.

  private fun iconReadsGive(answer: () -> Pair<Drawable, Int>) {
    every { repository.getWebsiteRoundIconAndColor(any(), any()) } answers { answer() }
  }

  private fun aKnownSiteStaysLoadingThenLoads() {
    val service = serviceWith(A).get()

    lookupOf(A).tryEmit(WebsiteLookup(Website(A).apply { title = "Known" }, fetchFailed = false, fromNetwork = false))
    repeat(30) {
      Thread.sleep(10)
      idle()
    }
    verify { repository.getWebsiteRoundIconAndColor(match { it.url == A }, any()) }
    assertThat(service.head(A).pageState).isEqualTo(PageState.Loading)

    fetchOf(A).tryEmit(WebsiteLookup(Website(A), fetchFailed = false))
    awaitState(service, A, PageState.Loaded)
  }

  @Test
  fun an_icon_that_cannot_be_read_says_nothing_of_the_page() {
    iconReadsGive { throw IllegalStateException("icon store broken") }
    aKnownSiteStaysLoadingThenLoads()
  }

  @Test
  fun an_icon_that_cannot_be_drawn_says_nothing_of_the_page() {
    // A mock drawable throws when it is drawn.
    iconReadsGive { Pair.create(mockk<Drawable>(), NO_COLOR) }
    aKnownSiteStaysLoadingThenLoads()
  }

  @Test
  fun a_page_that_cannot_be_read_still_fails_when_its_icon_cannot_either() {
    iconReadsGive { throw IllegalStateException("icon store broken") }
    val service = serviceWith(A).get()

    finishLookup(A, fetchFailed = true)

    awaitState(service, A, PageState.Failed)
  }

  private companion object {
    const val A = "https://a.example"
    const val B = "https://b.example"
  }
}
