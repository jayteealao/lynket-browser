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

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.browsing.amp.AmpResolverActivity
import arun.com.chromer.browsing.article.ArticleActivity
import arun.com.chromer.browsing.webview.fullWindowIntent
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Privacy
import arun.com.chromer.tabs.CATEGORY_INCOGNITO
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.tabs.isMarkedIncognito
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAppTask
import javax.inject.Inject

/**
 * With full incognito on (the tile), a browsing screen opened from a request made without the
 * incognito mark (a shortcut or a bubble made earlier) is incognito, the AMP screen too; and the
 * page keeps that mode when it is rebuilt or its task is looked for after the setting is off.
 */
@HiltAndroidTest
class BrowsingActivityIncognitoTest : LynketRobolectricSuite() {

  @Inject
  lateinit var tabs: TabsManager

  private val page = "http://127.0.0.1/x"

  @Before
  fun reset() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
  }

  private fun unmarked(activity: Class<*>) = Intent(application, activity).setData(Uri.parse(page))

  private fun article(intent: Intent = unmarked(ArticleActivity::class.java)) =
    Robolectric.buildActivity(ArticleActivity::class.java, intent).create()

  private fun ampScreen() =
    Robolectric.buildActivity(AmpResolverActivity::class.java, unmarked(AmpResolverActivity::class.java)).create().get()

  @Test
  fun withFullIncognitoOnAnUnmarkedRequestOpensAnIncognitoReaderAndAmpScreen() {
    preferences.fullIncognitoMode(true)

    assertThat(article().get().incognito).isTrue()
    assertThat(ampScreen().incognito).isTrue()
  }

  @Test
  fun withFullIncognitoOffAnUnmarkedRequestOpensANormalReaderAndAmpScreen() {
    assertThat(article().get().incognito).isFalse()
    assertThat(ampScreen().incognito).isFalse()
  }

  @Test
  fun aRequestWithOnlyTheCategoryOpensIncognito() {
    val intent = unmarked(ArticleActivity::class.java).addCategory(CATEGORY_INCOGNITO)

    assertThat(article(intent).get().incognito).isTrue()
  }

  @Test
  fun theFullWindowOfAnIncognitoBubblePageCarriesTheMarkThatOutlivesAReboot() {
    val incognito = fullWindowIntent(application, page, privacy = Privacy.Incognito, toolbarColour = 0)
    assertThat(incognito.hasCategory(CATEGORY_INCOGNITO)).isTrue()
    assertThat(incognito.isMarkedIncognito()).isTrue()

    val normal = fullWindowIntent(application, page, privacy = Privacy.Normal, toolbarColour = 0)
    assertThat(normal.hasCategory(CATEGORY_INCOGNITO)).isFalse()
    assertThat(normal.isMarkedIncognito()).isFalse()
  }

  @Test
  fun aPageMadeIncognitoByTheSettingStaysIncognitoWhenItIsRebuiltAfterTheSettingIsOff() {
    preferences.fullIncognitoMode(true)
    val controller = article().start().resume()
    assertThat(controller.get().incognito).isTrue()

    preferences.fullIncognitoMode(false)
    controller.recreate()

    assertThat(controller.get().incognito).isTrue()
  }

  @Test
  fun theTaskOfAPageMadeIncognitoByTheSettingIsNotReusedForANormalLinkAfterTheSettingIsOff() {
    preferences.fullIncognitoMode(true)
    val reader = article().get()
    val task = ShadowAppTask.newInstance().also {
      shadowOf(it).setTaskInfo(
        ActivityManager.RecentTaskInfo().apply {
          taskId = reader.taskId
          baseIntent = unmarked(ArticleActivity::class.java)
        }
      )
    }
    shadowOf(application.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
    preferences.fullIncognitoMode(false)
    val shadowApp = shadowOf(application)
    shadowApp.clearNextStartedActivities()

    tabs.openArticle(application, Website(page), privacy = Privacy.Normal)
    val normal = shadowApp.nextStartedActivity
    assertThat(normal?.component?.className).isEqualTo(ArticleActivity::class.java.name)
    assertThat(normal?.isMarkedIncognito()).isFalse()
    assertThat(shadowOf(task).hasMovedToFront()).isFalse()

    tabs.openArticle(application, Website(page), privacy = Privacy.Incognito)
    assertThat(shadowApp.nextStartedActivity).isNull()
    assertThat(shadowOf(task).hasMovedToFront()).isTrue()
  }
}
