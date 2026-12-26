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

package arun.com.chromer.browsing.customtabs

import android.app.Activity
import android.app.PendingIntent
import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.os.Bundle
import androidx.browser.customtabs.CustomTabsIntent
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.R
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.shared.Constants.EXTRA_KEY_INCOGNITO
import arun.com.chromer.shared.Privacy
import arun.com.chromer.tabs.isMarkedIncognito
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/**
 * The "Lynket options" item of each Custom Tab keeps that tab's mode: opening a normal tab after an
 * incognito one does not turn the incognito tab's options normal, nor the reverse.
 */
@HiltAndroidTest
class CustomTabsOptionsIntentTest : LynketRobolectricSuite() {

  private val provider = "com.android.chrome"

  private fun activityWithProvider(): Activity {
    clearPreferences()
    val pm = shadowOf(application.packageManager)
    pm.installPackage(PackageInfo().apply { packageName = provider })
    val service = ComponentName(provider, "$provider.CustomTabsService")
    pm.addServiceIfNotPresent(service)
    pm.addIntentFilterForService(service, IntentFilter("android.support.customtabs.action.CustomTabsService"))
    preferences.customTabPackage(provider)
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.bottomBar(false)
    return Robolectric.buildActivity(Activity::class.java).setup().get()
  }

  private fun optionsItem(built: CustomTabsIntent, titleRes: Int = R.string.chromer_options): PendingIntent {
    @Suppress("DEPRECATION")
    val items = built.intent.getParcelableArrayListExtra<Bundle>(CustomTabsIntent.EXTRA_MENU_ITEMS)!!
    val title = application.getString(titleRes)
    @Suppress("DEPRECATION")
    return items.first { it.getString(CustomTabsIntent.KEY_MENU_ITEM_TITLE) == title }
      .getParcelable<PendingIntent>(CustomTabsIntent.KEY_PENDING_INTENT)!!
  }

  private fun CustomTabsIntent.optionsAreIncognito(): Boolean =
    shadowOf(optionsItem(this)).savedIntent.getBooleanExtra(EXTRA_KEY_INCOGNITO, false)

  private fun tab(activity: Activity, incognito: Boolean) =
    CustomTabs(activity).forUrl("https://example.com/page", Privacy.of(incognito)).buildIntent()

  @Test
  fun anIncognitoTabKeepsIncognitoOptionsAfterANormalTabOpens() {
    val activity = activityWithProvider()

    val incognito = tab(activity, incognito = true)
    val normal = tab(activity, incognito = false)

    assertThat(incognito.optionsAreIncognito()).isTrue()
    assertThat(normal.optionsAreIncognito()).isFalse()
  }

  @Test
  fun aNormalTabKeepsNormalOptionsAfterAnIncognitoTabOpens() {
    val activity = activityWithProvider()

    val normal = tab(activity, incognito = false)
    val incognito = tab(activity, incognito = true)

    assertThat(normal.optionsAreIncognito()).isFalse()
    assertThat(incognito.optionsAreIncognito()).isTrue()
  }

  @Test
  fun theCopyLinkItemOfAnIncognitoTabIsMarkedAndKeptApartFromANormalTabs() {
    val activity = activityWithProvider()

    val incognito = optionsItem(tab(activity, incognito = true), R.string.copy_link)
    val normal = optionsItem(tab(activity, incognito = false), R.string.copy_link)

    assertThat(incognito).isNotEqualTo(normal)
    assertThat(shadowOf(incognito).savedIntent.isMarkedIncognito()).isTrue()
    assertThat(shadowOf(normal).savedIntent.isMarkedIncognito()).isFalse()
  }
}
