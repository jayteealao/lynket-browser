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

package arun.com.chromer.screenshot

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.browsing.customtabs.bottombar.BottomBarManager
import com.github.takahirom.roborazzi.captureRoboImage
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Custom Tab bottom bar as the browser draws it, at a phone's width: four actions in a tab
 * opened as a sheet (no Minimize), five in a full-screen tab.
 */
@HiltAndroidTest
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class BottomBarSheetGoldenTest : LynketRobolectricSuite() {

  /** The applied bar in an activity window, at the full width of the window. */
  private fun bar(minimize: Boolean): View {
    val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    val view = BottomBarManager.createBottomBarRemoteViews(activity, minimize = minimize)
      .apply(activity, FrameLayout(activity))
    activity.setContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    shadowOf(Looper.getMainLooper()).idle()
    return view
  }

  @Test
  fun bottomBar_sheet() {
    bar(minimize = false).captureRoboImage()
  }

  @Test
  fun bottomBar_full() {
    bar(minimize = true).captureRoboImage()
  }
}
