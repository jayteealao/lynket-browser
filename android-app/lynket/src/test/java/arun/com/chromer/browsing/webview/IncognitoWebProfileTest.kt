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

package arun.com.chromer.browsing.webview

import android.app.Application
import android.content.Context
import android.os.Looper
import android.webkit.WebView
import arun.com.chromer.util.debug.DebugHooks
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration
import java.util.Optional

/**
 * Incognito pages share one WebView profile, which is cleared after the last of them closes and
 * deleted at the next start, also after a kill.
 */
@RunWith(RobolectricTestRunner::class)
class IncognitoWebProfileTest {
  private val application: Application get() = RuntimeEnvironment.getApplication()
  private val api = FakeWebProfileApi()
  private val name = IncognitoWebProfile.PROFILE_NAME

  @Before
  fun setUp() {
    api.supported = true
  }

  private fun profile(hooks: DebugHooks? = null) =
    IncognitoWebProfile(application, api, Optional.ofNullable(hooks), CoroutineScope(Dispatchers.Unconfined))

  private fun idle() = shadowOf(Looper.getMainLooper()).idle()

  private fun IncognitoWebProfile.open(): Pair<WebView, () -> Boolean> {
    var ready = false
    val view = WebView(application)
    attach(view) { ready = true }
    idle()
    return view to { ready }
  }

  @Test
  fun theFirstPageDeletesTheOldProfileThenUsesItThenLoads() {
    val profile = profile()
    var calledBeforeReady: List<String>? = null
    val view = WebView(application)
    profile.attach(view) { calledBeforeReady = api.calls.toList() }
    idle()

    assertThat(calledBeforeReady).containsExactly("delete $name", "use $name").inOrder()
    assertThat(profile.markerFile().readText()).isEqualTo(IncognitoWebProfile.PROFILE)
  }

  @Test
  fun aProfileThatCannotBeDeletedIsClearedBeforeThePageLoads() {
    api.deleteThrows = true
    var calledBeforeReady: List<String>? = null
    profile().attach(WebView(application)) { calledBeforeReady = api.calls.toList() }
    idle()

    assertThat(calledBeforeReady).containsExactly("delete $name", "use $name", "clear $name").inOrder()
  }

  @Test
  fun theProfileIsClearedOnlyAfterTheLastPage() {
    val profile = profile()
    val (first, _) = profile.open()
    val (second, _) = profile.open()

    profile.release(first)
    idle()
    assertThat(api.calls).doesNotContain("clear $name")

    profile.release(second)
    assertThat(api.calls).doesNotContain("clear $name")
    idle()
    assertThat(api.calls.count { it == "clear $name" }).isEqualTo(1)
    // Only the first page of the process deletes.
    assertThat(api.calls.count { it == "delete $name" }).isEqualTo(1)
  }

  @Test
  fun aPageBuiltAgainBeforeTheClearKeepsTheSession() {
    val profile = profile()
    val (view, _) = profile.open()

    profile.release(view)
    profile.open()
    idle()

    assertThat(api.calls).doesNotContain("clear $name")
  }

  @Test
  fun aPageStoppedForRebuildingKeepsTheSessionBeforeAndAfterTheNewPageAttaches() {
    val profile = profile()
    val (view, _) = profile.open()

    profile.release(view, keepSession = true)
    // The rebuilt screen attaches only after the main thread did the work queued before it.
    idle()
    assertThat(api.calls).doesNotContain("clear $name")
    profile.open()
    idle()
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))

    assertThat(api.calls).doesNotContain("clear $name")
  }

  @Test
  fun aPageStoppedForRebuildingThatIsNeverBuiltAgainClearsTheProfileLater() {
    val profile = profile()
    val (view, _) = profile.open()

    profile.release(view, keepSession = true)
    idle()
    assertThat(api.calls).doesNotContain("clear $name")
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))

    assertThat(api.calls.count { it == "clear $name" }).isEqualTo(1)
  }

  @Test
  fun withoutProfilesThePageLoadsAtOnceAndTheSharedCacheIsEmptiedAfterTheLast() {
    api.supported = false
    val profile = profile()
    var ready = false
    val view = WebView(application)
    profile.attach(view) { ready = true }

    assertThat(ready).isTrue()
    assertThat(api.calls).isEmpty()
    profile.release(view)
    idle()
    assertThat(shadowOf(view).wasClearCacheCalled()).isTrue()
    assertThat(api.calls).isEmpty()
    assertThat(profile.markerFile().readText()).isEqualTo(IncognitoWebProfile.SHARED)
  }

  @Test
  fun theDebugSwitchActsAsAWebViewWithoutProfiles() {
    val off = object : DebugHooks {
      override fun webProfilesOff(context: Context) = true
    }
    assertThat(profile(off).supported).isFalse()
    assertThat(profile().supported).isTrue()
    api.supported = false
    assertThat(profile().supported).isFalse()
  }

  @Test
  fun theStartWithNoMarkerCallsNothing() {
    profile().cleanUpAtStart()
    idle()

    assertThat(api.calls).isEmpty()
  }

  @Test
  fun theStartAfterAKillDeletesTheProfileAndTheMarker() {
    val profile = profile()
    profile.markerFile().apply { parentFile?.mkdirs(); writeText(IncognitoWebProfile.PROFILE) }
    api.existing += name

    profile.cleanUpAtStart()
    idle()

    assertThat(api.calls).containsExactly("delete $name")
    assertThat(profile.markerFile().exists()).isFalse()
  }

  @Test
  fun aDeleteThatFailsAtStartKeepsTheMarker() {
    val profile = profile()
    profile.markerFile().apply { parentFile?.mkdirs(); writeText(IncognitoWebProfile.PROFILE) }
    api.deleteThrows = true

    profile.cleanUpAtStart()
    idle()

    assertThat(api.calls).containsExactly("delete $name")
    assertThat(profile.markerFile().exists()).isTrue()
  }

  @Test
  fun theStartAfterAKillWithoutProfilesEmptiesTheSharedCache() {
    api.supported = false
    val profile = profile()
    profile.markerFile().apply { parentFile?.mkdirs(); writeText(IncognitoWebProfile.SHARED) }
    val cached = IncognitoWebProfile.WEB_VIEW_CACHES.map { folder ->
      File(File(application.cacheDir, folder), "Default/HTTP Cache/entry").apply { parentFile?.mkdirs(); writeText("page") }
    }

    profile.cleanUpAtStart()
    idle()

    cached.forEach { assertThat(it.exists()).isFalse() }
    assertThat(profile.markerFile().exists()).isFalse()
    assertThat(api.calls).isEmpty()
  }

  @Test
  fun theSharedCacheStaysWhileANormalPageMayUseIt() {
    api.supported = false
    val profile = profile()
    profile.markerFile().apply { parentFile?.mkdirs(); writeText(IncognitoWebProfile.SHARED) }
    val cached = File(File(application.cacheDir, "WebView"), "entry").apply { parentFile?.mkdirs(); writeText("page") }

    profile.webViewMade()
    profile.cleanUpAtStart()
    idle()

    assertThat(cached.exists()).isTrue()
    assertThat(profile.markerFile().exists()).isTrue()
  }

  @Test
  fun aPageOpenedWhileTheStartDeletesKeepsItsMarker() {
    val dispatcher = StandardTestDispatcher()
    val profile = IncognitoWebProfile(application, api, Optional.empty(), CoroutineScope(dispatcher))
    profile.markerFile().apply { parentFile?.mkdirs(); writeText(IncognitoWebProfile.PROFILE) }

    profile.cleanUpAtStart()
    dispatcher.scheduler.advanceUntilIdle()
    // The delete of the old profile ran on the main thread; the marker delete waits on the scope.
    idle()
    assertThat(api.calls).containsExactly("delete $name")
    var ready = false
    profile.attach(WebView(application)) { ready = true }
    dispatcher.scheduler.advanceUntilIdle()
    idle()

    assertThat(ready).isTrue()
    assertThat(profile.markerFile().exists()).isTrue()
  }

  @Test
  fun aPageClosedBeforeItsMarkerIsWrittenLoadsNothing() {
    val profile = profile()
    var ready = false
    val view = WebView(application)
    profile.attach(view) { ready = true }

    profile.release(view)
    idle()

    assertThat(ready).isFalse()
  }

  @Test
  fun theStartDoesNothingOnceAPageIsOpen() {
    val profile = profile()
    profile.open()
    api.calls.clear()

    profile.cleanUpAtStart()
    idle()

    assertThat(api.calls).isEmpty()
    assertThat(profile.markerFile().exists()).isTrue()
  }

  @Test
  fun aWebViewPackageThatFailsMeansNoProfilesAndKeepsTheMarker() {
    val profile = profile()
    profile.markerFile().apply { parentFile?.mkdirs(); writeText(IncognitoWebProfile.PROFILE) }
    api.packageFails = true

    assertThat(profile.supported).isFalse()
    profile.cleanUpAtStart()
    idle()

    assertThat(profile.markerFile().exists()).isTrue()
    // The next start, with a working WebView, deletes the profile of the killed session.
    api.packageFails = false
    api.existing += name
    val nextStart = profile()
    nextStart.cleanUpAtStart()
    idle()
    assertThat(api.calls).contains("delete $name")
    assertThat(nextStart.markerFile().exists()).isFalse()
  }

  @Test
  fun aProfileThatCannotBeUsedLoadsNothingAndSaysSo() {
    api.useFails = true
    var ready = false
    var failed = false

    profile().attach(WebView(application), onReady = { ready = true }, onFailed = { failed = true })
    idle()

    assertThat(ready).isFalse()
    assertThat(failed).isTrue()
  }

  @Test
  fun aDeleteThatFailsForAnyReasonAtStartKeepsTheMarker() {
    val profile = profile()
    assertThat(profile.supported).isTrue()
    profile.markerFile().apply { parentFile?.mkdirs(); writeText(IncognitoWebProfile.PROFILE) }
    api.packageFails = true

    profile.cleanUpAtStart()
    idle()

    assertThat(api.calls).containsExactly("delete $name")
    assertThat(profile.markerFile().exists()).isTrue()
  }
}
