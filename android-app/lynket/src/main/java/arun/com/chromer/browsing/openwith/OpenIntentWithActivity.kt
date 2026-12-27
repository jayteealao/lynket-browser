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

package arun.com.chromer.browsing.openwith

import android.content.Intent
import android.content.Intent.ACTION_VIEW
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import arun.com.chromer.R
import arun.com.chromer.browsing.customtabs.browsingUrl
import arun.com.chromer.shared.base.activity.BaseActivity
import arun.com.chromer.ui.settings.components.AppPickerSheet
import arun.com.chromer.ui.theme.ChromerThemeFromSettings
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber

/** "Open with…": a sheet of the apps that open the page (Lynket excluded); a pick opens it there. */
@AndroidEntryPoint
class OpenIntentWithActivity : BaseActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    val url = intent.browsingUrl()
    if (url == null) {
      Toast.makeText(this, getString(R.string.invalid_link), Toast.LENGTH_SHORT).show()
      finish()
      return
    }
    val webSiteIntent = Intent(ACTION_VIEW, Uri.parse(url))
    setContent {
      ChromerThemeFromSettings {
        AppPickerSheet(
          title = getString(R.string.open_with),
          subtitle = url,
          intent = webSiteIntent,
          onPick = { app -> openWith(url, app.component) },
          onDismiss = ::finish,
        )
      }
    }
  }
}

/**
 * The intent that opens [page] in the app of [component]. It joins that app's task as it is: an
 * earlier screen of the app stays under the page, and Back returns to it.
 */
internal fun openWithIntent(page: String, component: ComponentName): Intent =
  Intent(ACTION_VIEW, Uri.parse(page)).apply {
    this.component = component
    flags = FLAG_ACTIVITY_NEW_TASK
  }

/** Opens [page] in the app of [component], or says that app could not, then closes this screen. */
internal fun Activity.openWith(page: String, component: ComponentName) {
  try {
    startActivity(openWithIntent(page, component))
  } catch (e: ActivityNotFoundException) {
    refused(e)
  } catch (e: SecurityException) {
    refused(e)
  }
  finish()
}

private fun Activity.refused(e: Exception) {
  // The app is gone, disabled or does not let Lynket start it. No address in the log.
  Timber.w(e, "The picked app could not open the link")
  Toast.makeText(this, R.string.open_with_failed, Toast.LENGTH_SHORT).show()
}
