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

package arun.com.chromer.app

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import arun.com.chromer.tabs.ui.TabsActivity
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The entries of the built (merged debug) manifest: the Tabs screen is not open to other apps, and
 * the permissions that no code uses are not requested.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ManifestEntriesTest {

  private val application: Application = RuntimeEnvironment.getApplication()

  @Test
  fun theTabsScreenIsNotExported() {
    val info = application.packageManager.getActivityInfo(ComponentName(application, TabsActivity::class.java), 0)

    assertThat(info.exported).isFalse()
  }

  @Test
  fun theUnusedPermissionsAreNotRequested() {
    val requested = application.packageManager
      .getPackageInfo(application.packageName, PackageManager.GET_PERMISSIONS)
      .requestedPermissions.orEmpty().toList()

    assertThat(requested).containsNoneOf(
      "android.permission.ACCESS_WIFI_STATE",
      "android.permission.GET_TASKS",
      "android.permission.REORDER_TASKS",
      "android.permission.WAKE_LOCK",
    )
    // The ones the app uses stay.
    assertThat(requested).containsAtLeast("android.permission.INTERNET", "android.permission.SYSTEM_ALERT_WINDOW")
  }
}
