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

package arun.com.chromer.browsing.webview

import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import javax.inject.Inject

/**
 * The WebView profile calls that keep incognito pages apart. A profile holds its own cookies,
 * site storage and cache. Each call is for the main thread.
 */
interface WebProfileApi {
  /** Whether this phone's WebView can give a page its own profile. */
  fun profilesSupported(): Boolean

  /** Whether the WebView can delete all data of a profile in one call. */
  fun deleteBrowsingDataSupported(): Boolean

  /**
   * Deletes the profile [name] with its data: true when it existed, false when it did not. Throws
   * [IllegalStateException] while this process has the profile loaded.
   */
  fun deleteProfile(name: String): Boolean

  /** Gives [view] the profile [name], made when missing; before any other use of [view]. */
  fun useProfile(view: WebView, name: String)

  /** Deletes the cookies, site storage and cache of the profile [name], then calls [done]. */
  fun clearProfile(name: String, done: () -> Unit)
}

/** [WebProfileApi] through androidx.webkit, each call behind its feature check. */
class AndroidxWebProfileApi @Inject constructor() : WebProfileApi {
  override fun profilesSupported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

  override fun deleteBrowsingDataSupported(): Boolean =
    WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)

  override fun deleteProfile(name: String): Boolean {
    if (!profilesSupported()) return false
    return ProfileStore.getInstance().deleteProfile(name)
  }

  override fun useProfile(view: WebView, name: String) {
    if (!profilesSupported()) return
    WebViewCompat.setProfile(view, name)
  }

  override fun clearProfile(name: String, done: () -> Unit) {
    val profile = if (profilesSupported()) ProfileStore.getInstance().getProfile(name) else null
    if (profile == null) {
      done()
      return
    }
    if (deleteBrowsingDataSupported()) {
      WebStorageCompat.deleteBrowsingData(profile.webStorage) { done() }
      return
    }
    // An older WebView: cookies and site storage here; the cache goes with the last page's
    // clearCache before it is destroyed.
    profile.webStorage.deleteAllData()
    profile.cookieManager.removeAllCookies { done() }
  }
}
