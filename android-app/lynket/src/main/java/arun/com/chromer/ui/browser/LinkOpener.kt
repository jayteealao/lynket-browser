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

package arun.com.chromer.ui.browser

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import arun.com.chromer.tabs.TabsManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** Reaches the one place that decides how a link opens, from a screen that Hilt does not inject. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface LinkOpenerEntryPoint {
  fun tabsManager(): TabsManager
}

/** The app's [TabsManager], so a link opened inside Lynket follows the person's settings. */
@Composable
fun rememberTabsManager(): TabsManager {
  val application = LocalContext.current.applicationContext
  return remember(application) {
    EntryPointAccessors.fromApplication(application, LinkOpenerEntryPoint::class.java).tabsManager()
  }
}
