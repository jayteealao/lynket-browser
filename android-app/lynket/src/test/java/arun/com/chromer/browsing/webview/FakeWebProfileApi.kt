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
import org.robolectric.Shadows.shadowOf
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The profile calls for JVM tests: Robolectric has no WebView, so profiles read unsupported unless
 * a test sets [supported]. Every call is logged in [calls], in order.
 */
@Singleton
class FakeWebProfileApi @Inject constructor() : WebProfileApi {
  var supported = false
  var deleteBrowsingData = true
  var deleteThrows = false
  /** Whether a profile of each name exists, for [deleteProfile]'s answer. */
  val existing = mutableSetOf<String>()
  val calls = mutableListOf<String>()
  /** For each [useProfile], whether the view had loaded an address before it. */
  val loadedBeforeProfile = mutableListOf<Boolean>()

  override fun profilesSupported(): Boolean = supported

  override fun deleteBrowsingDataSupported(): Boolean = deleteBrowsingData

  override fun deleteProfile(name: String): Boolean {
    calls += "delete $name"
    if (deleteThrows) throw IllegalStateException("profile $name is loaded")
    return existing.remove(name)
  }

  override fun useProfile(view: WebView, name: String) {
    calls += "use $name"
    loadedBeforeProfile += shadowOf(view).lastLoadedUrl != null
    existing += name
  }

  override fun clearProfile(name: String, done: () -> Unit) {
    calls += "clear $name"
    done()
  }

  fun reset() {
    supported = false
    deleteBrowsingData = true
    deleteThrows = false
    existing.clear()
    calls.clear()
    loadedBeforeProfile.clear()
  }
}
