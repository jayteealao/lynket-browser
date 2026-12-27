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

package arun.com.chromer.ui.settings

import android.app.Application
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.spyk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Collections

/** Browsing options read the app icons of their rows off the main thread. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class AppRowIconThreadTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val context: Application get() = ApplicationProvider.getApplicationContext()

  @Test
  fun appIconsAreReadOffTheMainThread() {
    val threads = Collections.synchronizedList(mutableListOf<Thread>())
    val real = context.packageManager
    val recording = spyk(real)
    every { recording.getApplicationIcon(any<String>()) } answers {
      threads += Thread.currentThread()
      real.getApplicationIcon(firstArg<String>())
    }
    val withRecording = object : ContextWrapper(context) {
      override fun getPackageManager(): PackageManager = recording
    }
    val installed = context.packageName
    val labels = AppLabels(
      providerPackage = installed,
      providerName = "Provider",
      secondaryPackage = installed,
      secondaryName = "Secondary",
      favSharePackage = installed,
      favShareName = "Share",
    )

    composeRule.setContent {
      CompositionLocalProvider(LocalContext provides withRecording) {
        ChromerTheme(themeMode = ThemeMode.Light) {
          BrowsingOptionsContent(SettingsValues.from(emptyPreferences(), context), labels, onBack = {}, onSet = { _, _ -> }, onOpen = {}, onPickApp = {})
        }
      }
    }
    composeRule.waitUntil(10_000) { threads.isNotEmpty() }
    composeRule.waitForIdle()

    val main = Looper.getMainLooper().thread
    assertThat(threads).isNotEmpty()
    assertThat(threads.filter { it == main }).isEmpty()
  }
}
