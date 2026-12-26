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

import android.app.Application
import androidx.core.content.ContextCompat
import app.cash.turbine.test
import arun.com.chromer.R
import arun.com.chromer.data.Result
import arun.com.chromer.data.website.WebsiteRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.home.MainDispatcherRule
import arun.com.chromer.settings.Preferences
import arun.com.chromer.shared.Constants
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The browsing activities read the website, the toolbar colour and the task description from
 * these streams. Like the LiveData fields they replace, each stream gives its latest value to a
 * late collector and delivers equal values again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BrowsingViewModelTest {

  @get:Rule
  val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher())

  private val application: Application get() = RuntimeEnvironment.getApplication()

  private val url = "https://example.com/page"

  private val preferences = mockk<Preferences> {
    every { dynamiceToolbarEnabledAndWebEnabled() } returns false
  }

  private fun repository(website: Website = Website(url).apply { title = "Example" }) =
    mockk<WebsiteRepository> {
      every { getWebsite(url, privacy = any()) } returns flowOf(website)
      every { getWebsiteWithoutHistory(url, privacy = any()) } returns flowOf(website)
      every { getWebsiteWithoutSaving(url) } returns flowOf(website)
      every { getWebsiteIconWithPlaceholderAndColor(any(), any()) } returns android.util.Pair(null, Constants.NO_COLOR)
    }

  private fun vm(repo: WebsiteRepository = repository()) = BrowsingViewModel(application, preferences, repo)

  @Test
  fun theToolbarColourStartsAtThePrimaryColour() = runTest {
    vm().toolbarColor.test {
      assertThat(awaitItem()).isEqualTo(ContextCompat.getColor(application, R.color.colorPrimary))
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun aLoadedWebsiteReachesALateCollector() = runTest {
    val vm = vm()
    vm.loadWebSiteDetails(url, privacy = Privacy.Normal)

    vm.website.test {
      val result = awaitItem()
      assertThat(result).isInstanceOf(Result.Success::class.java)
      assertThat((result as Result.Success).data!!.url).isEqualTo(url)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun equalResultsAreBothDelivered() = runTest {
    val vm = vm()
    vm.website.test {
      val same = Result.Success(Website(url))
      vm.website.tryEmit(same)
      vm.website.tryEmit(same)
      assertThat(awaitItem()).isSameInstanceAs(same)
      assertThat(awaitItem()).isSameInstanceAs(same)
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun aLoadedWebsiteSetsTheTaskDescription() = runTest {
    val vm = vm()
    vm.activityDescription.test {
      vm.loadWebSiteDetails(url, privacy = Privacy.Normal)
      assertThat(awaitItem().label).isEqualTo("Example")
      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun anIncognitoPageReadsWithoutSaving() = runTest {
    val repo = repository()
    val vm = vm(repo)
    vm.loadWebSiteDetails(url, Privacy.Incognito)

    vm.website.test {
      val result = awaitItem()
      assertThat((result as Result.Success).data!!.url).isEqualTo(url)
      cancelAndIgnoreRemainingEvents()
    }
    verify(exactly = 1) { repo.getWebsiteWithoutSaving(url) }
    verify(exactly = 0) { repo.getWebsite(any(), privacy = any()) }
    verify(exactly = 0) { repo.getWebsiteWithoutHistory(any(), privacy = any()) }
  }

  @Test
  fun anIncognitoPageIsOnlyIncognitoModeInRecentsWithNoIcon() = runTest {
    val repo = repository()
    val vm = vm(repo)
    vm.activityDescription.test {
      vm.loadWebSiteDetails(url, Privacy.Incognito)
      val task = awaitItem()
      assertThat(task.label).isEqualTo(application.getString(R.string.incognito_mode))
      @Suppress("DEPRECATION") // sdlc-debt: TaskDescription.getIcon is deprecated and is the only public read of the bitmap; check the TaskDescriptionCompat the view model builds instead, then drop this suppression
      assertThat(task.icon).isNull()
      expectNoEvents()
      cancelAndIgnoreRemainingEvents()
    }
    verify(exactly = 0) { repo.getWebsiteIconWithPlaceholderAndColor(any(), any()) }
  }

  @Test
  fun lateDetailsOfAnEarlierPageNeverReachTheNewerPage() = runTest {
    val a = "https://example.com/a"
    val b = "https://example.com/b"
    val slowA = CompletableDeferred<Website>()
    val fastB = CompletableDeferred<Website>()
    var finishedA = false
    var finishedB = false
    val repo = mockk<WebsiteRepository> {
      every { getWebsite(a, privacy = any()) } returns flow { emit(slowA.await()); finishedA = true }
      every { getWebsite(b, privacy = any()) } returns flow { emit(fastB.await()); finishedB = true }
      every { getWebsiteIconWithPlaceholderAndColor(any(), any()) } returns android.util.Pair(null, Constants.NO_COLOR)
    }
    val vm = vm(repo)

    vm.website.test {
      vm.loadWebSiteDetails(a, Privacy.Normal)
      vm.loadWebSiteDetails(b, Privacy.Normal)
      fastB.complete(Website(b).apply { title = "B" })
      assertThat((awaitItem() as Result.Success).data!!.url).isEqualTo(b)
      slowA.complete(Website(a).apply { title = "A" })
      // Both lookups run to their end, so both visits are recorded.
      for (i in 0 until 200) {
        if (finishedA && finishedB) break
        Thread.sleep(10)
      }
      assertThat(finishedA).isTrue()
      assertThat(finishedB).isTrue()
      // A's value left its lookup before the lookup finished; it has had time to arrive.
      Thread.sleep(300)
      expectNoEvents()
      cancelAndIgnoreRemainingEvents()
    }
    for (i in 0 until 200) {
      if (vm.activityDescription.replayCache.isNotEmpty()) break
      Thread.sleep(10)
    }
    Thread.sleep(50)
    assertThat(vm.activityDescription.replayCache.last().label).isEqualTo("B")
    verify(exactly = 1) { repo.getWebsite(a, privacy = any()) }
    verify(exactly = 1) { repo.getWebsite(b, privacy = any()) }
  }

  @Test
  fun anEarlierPagesSlowIconNeverSetsTheDescriptionOfTheNewerPage() = runTest {
    val a = "https://example.com/a"
    val b = "https://example.com/b"
    val green = 0xFF00FF00.toInt()
    val iconRead = java.util.concurrent.CountDownLatch(1)
    val iconStarted = java.util.concurrent.CountDownLatch(1)
    val repo = mockk<WebsiteRepository> {
      every { getWebsite(a, privacy = any()) } returns flowOf(Website(a).apply { title = "A" })
      every { getWebsite(b, privacy = any()) } returns flow { throw java.io.IOException("offline") }
      every { getWebsiteIconWithPlaceholderAndColor(any(), any()) } answers {
        iconStarted.countDown()
        iconRead.await()
        android.util.Pair(null, green)
      }
    }
    val dynamic = mockk<Preferences> { every { dynamiceToolbarEnabledAndWebEnabled() } returns true }
    val vm = BrowsingViewModel(application, dynamic, repo)

    vm.loadWebSiteDetails(a, Privacy.Normal)
    assertThat(iconStarted.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue()
    vm.loadWebSiteDetails(b, Privacy.Normal)
    iconRead.countDown()
    Thread.sleep(300)

    assertThat(vm.toolbarColor.replayCache.last()).isNotEqualTo(green)
    @Suppress("DEPRECATION") // sdlc-debt: TaskDescription.getPrimaryColor is the only public read of the colour; check the TaskDescriptionCompat the view model builds instead, then drop this suppression
    val colours = vm.activityDescription.replayCache.map { it.primaryColor }
    assertThat(colours).doesNotContain(green)
  }
}
