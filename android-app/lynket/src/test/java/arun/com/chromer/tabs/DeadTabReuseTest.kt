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
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Looper
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.appdetect.LinkSource
import arun.com.chromer.browsing.amp.openFoundAmpPage
import arun.com.chromer.browsing.article.ArticleActivity
import arun.com.chromer.browsing.customtabs.CustomTabActivity
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Constants
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.After
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAppTask
import javax.inject.Inject

/**
 * A tab whose browser was stopped leaves a task that holds only Lynket's Custom Tab activity, on
 * top (numActivities 1, as a device showed). Brought forward, it closed itself and the link was
 * lost. Such a task is removed and the link opens in a new tab; a live tab, a tab that is still
 * starting and an article are brought forward as before.
 */
@HiltAndroidTest
class DeadTabReuseTest : LynketRobolectricSuite() {

  private val url = "https://www.example.com/dead"

  private val customTab = CustomTabActivity::class.java

  @After
  fun forgetStartingTabs() {
    CustomTabActivity.startingTasks.clear()
  }

  /** One task of [address]: [activities] activities in it, and [top] on top. */
  private fun task(
    id: Int,
    address: String = url,
    base: Class<*> = customTab,
    activities: Int,
    top: ComponentName?,
    incognito: Boolean = false,
  ): ActivityManager.AppTask = ShadowAppTask.newInstance().also { task ->
    shadowOf(task).setTaskInfo(
      ActivityManager.RecentTaskInfo().apply {
        taskId = id
        numActivities = activities
        topActivity = top
        baseIntent = Intent(application, base).setData(Uri.parse(address)).apply {
          if (incognito) putExtra(Constants.EXTRA_KEY_INCOGNITO, true)
        }
      }
    )
  }

  private fun setTasks(vararg tasks: ActivityManager.AppTask) {
    shadowOf(application.getSystemService(ActivityManager::class.java)).setAppTasks(tasks.toList())
  }

  private fun dead(id: Int, address: String = url, incognito: Boolean = false) =
    task(id, address, activities = 1, top = ComponentName(application, customTab), incognito = incognito)

  /** The browser's page is on top: a running tab. */
  private fun live(id: Int, address: String = url) =
    task(id, address, activities = 2, top = ComponentName("com.android.chrome", "org.chromium.chrome.browser.customtabs.CustomTabActivity"))

  private fun slideOver() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.useWebView(true)
    shadowOf(application).clearNextStartedActivities()
  }

  /** openUrl() starts the tab from a background coroutine, so wait for it (bounded). */
  private fun startedWithin(timeoutMs: Long = 3_000): Intent? {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      shadowOf(application).nextStartedActivity?.let { return it }
      Thread.sleep(10)
    }
    return null
  }

  @Inject
  lateinit var tabs: TabsManager

  @Test
  fun aDeadNormalTabIsRemovedAndTheLinkOpensInANewTab() {
    slideOver()
    val gone = dead(41)
    setTasks(gone)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    val started = startedWithin()
    assertThat(started?.dataString).isEqualTo(url)
    assertThat(started?.isMarkedIncognito()).isFalse()
    assertThat(shadowOf(gone).isFinishedAndRemoved).isTrue()
    assertThat(shadowOf(gone).hasMovedToFront()).isFalse()
  }

  @Test
  fun aDeadIncognitoTabIsRemovedAndTheLinkOpensInANewIncognitoTab() {
    slideOver()
    val gone = dead(42, incognito = true)
    setTasks(gone)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Incognito)

    val started = startedWithin()
    assertThat(started?.dataString).isEqualTo(url)
    assertThat(started?.isMarkedIncognito()).isTrue()
    assertThat(shadowOf(gone).isFinishedAndRemoved).isTrue()
  }

  @Test
  fun aLiveTabComesForwardAndNothingStarts() {
    slideOver()
    val running = live(43)
    setTasks(running)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    assertThat(startedWithin(1_000)).isNull()
    assertThat(shadowOf(running).hasMovedToFront()).isTrue()
    assertThat(shadowOf(running).isFinishedAndRemoved).isFalse()
  }

  @Test
  fun aTabStillStartingIsNotRemovedByASecondOpenOfItsLink() {
    slideOver()
    // Opened a moment ago: the browser's page has not landed yet, so only Lynket's activity is in it.
    val starting = dead(44)
    CustomTabActivity.startingTasks.add(44)
    setTasks(starting)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    assertThat(startedWithin(1_000)).isNull()
    assertThat(shadowOf(starting).isFinishedAndRemoved).isFalse()
    assertThat(shadowOf(starting).hasMovedToFront()).isTrue()
  }

  @Test
  fun aDeadTabBehindItIsSkippedForALiveTabOfThePage() {
    slideOver()
    val gone = dead(45)
    val running = live(46)
    setTasks(gone, running)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    assertThat(startedWithin(1_000)).isNull()
    assertThat(shadowOf(gone).isFinishedAndRemoved).isTrue()
    assertThat(shadowOf(running).hasMovedToFront()).isTrue()
  }

  @Test
  fun inAmpModeADeadTabOfTheAmpPageOpensANewTab() {
    slideOver()
    val amp = "https://www.example.com/amp/dead"
    val gone = dead(47, address = amp)
    setTasks(gone)

    openFoundAmpPage(application, tabs, Website(url).apply { ampUrl = amp }, privacy = Privacy.Normal, linkSource = LinkSource.NONE)

    val started = startedWithin()
    assertThat(started?.dataString).isEqualTo(amp)
    assertThat(shadowOf(gone).isFinishedAndRemoved).isTrue()
  }

  @Test
  fun anArticleOfThePageStillComesForwardInArticleMode() {
    slideOver()
    preferences.articleMode(true)
    // An article task holds only the reader, on top: it is alive.
    val article = task(48, base = ArticleActivity::class.java, activities = 1, top = ComponentName(application, ArticleActivity::class.java))
    setTasks(article)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    assertThat(startedWithin(1_000)).isNull()
    assertThat(shadowOf(article).hasMovedToFront()).isTrue()
    assertThat(shadowOf(article).isFinishedAndRemoved).isFalse()
  }

  @Test
  fun closingTheTabOfAPageWhoseBrowserDiedRemovesItsTask() {
    val gone = dead(49)
    setTasks(gone)

    assertThat(tabs.finishTabByUrl(application, Website(url), null)).isTrue()
    assertThat(shadowOf(gone).isFinishedAndRemoved).isTrue()
  }

  @Test
  fun bringingForwardTheTabOfAPageWhoseBrowserDiedReportsNoTab() {
    val gone = dead(50)
    setTasks(gone)

    // The caller then opens the page anew.
    assertThat(tabs.reOrderTabByUrl(application, Website(url), null)).isFalse()
    assertThat(shadowOf(gone).isFinishedAndRemoved).isTrue()
    assertThat(shadowOf(gone).hasMovedToFront()).isFalse()
  }
}
