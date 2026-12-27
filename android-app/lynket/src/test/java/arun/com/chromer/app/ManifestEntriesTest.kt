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
import arun.com.chromer.R
import arun.com.chromer.tabs.ui.TabsActivity
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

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

  @Test
  fun theExportedDebugStubsAreGuardedByTheDumpPermission() {
    val stubs = listOf(
      "arun.com.chromer.debug.VoiceStubActivity",
      "arun.com.chromer.debug.VoiceStubTranslucent",
      "arun.com.chromer.debug.ChooserProbeActivity",
      "arun.com.chromer.debug.OpenTabsActivity",
    )

    stubs.forEach { name ->
      val info = application.packageManager.getActivityInfo(
        ComponentName(application.packageName, name),
        PackageManager.MATCH_DISABLED_COMPONENTS,
      )
      assertThat(info.exported).isTrue()
      assertThat(info.permission).isEqualTo("android.permission.DUMP")
    }
  }

  /** The target package and class of each shortcut intent, as the launcher reads them. */
  private fun shortcutTargets(): List<Pair<String, String?>> {
    val targets = mutableListOf<Pair<String, String?>>()
    application.resources.getXml(R.xml.shortcuts).use { parser ->
      while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType != XmlPullParser.START_TAG || parser.name != "intent") continue
        val packageRes = parser.getAttributeResourceValue(ANDROID, "targetPackage", 0)
        val target = if (packageRes != 0) application.getString(packageRes) else parser.getAttributeValue(ANDROID, "targetPackage")
        targets += target to parser.getAttributeValue(ANDROID, "targetClass")
      }
    }
    return targets
  }

  @Test
  fun eachShortcutOpensTheBuildItBelongsTo() {
    val targets = shortcutTargets()

    assertThat(targets).hasSize(3)
    assertThat(application.packageName).isEqualTo("arun.com.chromer.debug")
    targets.forEach { (target, _) -> assertThat(target).isEqualTo(application.packageName) }
  }

  @Test
  fun theTabsShortcutStillNamesTheTabsScreen() {
    assertThat(shortcutTargets().map { it.second }).contains(TabsActivity::class.java.name)
  }

  private companion object {
    const val ANDROID = "http://schemas.android.com/apk/res/android"
  }
}
