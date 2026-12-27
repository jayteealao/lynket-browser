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

package arun.com.chromer.debug

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import arun.com.chromer.tabs.ui.TabsActivity

/**
 * Debug build only: the Tabs screen is not exported, so the device checks start it through this
 * screen (`adb shell am start -n <package>/arun.com.chromer.debug.OpenTabsActivity`), which opens
 * it as the Tabs shortcut does and closes. It draws nothing.
 */
class OpenTabsActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    startActivity(Intent(this, TabsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    finish()
  }
}
