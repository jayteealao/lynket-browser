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
import android.net.Uri
import android.os.Bundle

/**
 * Sends its link through the system chooser, as an app does with `Intent.createChooser`, for the
 * device check of the app a link came from: the shell cannot build a chooser intent itself.
 * `adb shell am start -n arun.com.chromer.debug/arun.com.chromer.debug.ChooserProbeActivity
 * -d <url>`. It draws nothing and finishes at once; its own package is never taken as a link
 * source, so the source the app reads is the app in front before it, unless the chooser is taken.
 */
class ChooserProbeActivity : Activity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val link = Intent(Intent.ACTION_VIEW, intent.data ?: Uri.parse("https://example.com/"))
    startActivity(Intent.createChooser(link, null))
    finish()
  }
}
