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

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import arun.com.chromer.di.hilt.ApplicationScope
import arun.com.chromer.util.debug.DebugHooks
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Optional
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the web data of incognito pages apart from normal pages.
 *
 * Where the WebView has separate profiles, every incognito page (a tab, a web head page or a
 * bubble) uses the one profile [PROFILE_NAME]. Its cookies, site storage and cache are deleted
 * after the last incognito page closes, and the profile itself at the next start: the WebView
 * cannot delete a profile this process has loaded. A marker file says that a profile was made, so
 * the next start deletes it also after the app was killed.
 *
 * Without separate profiles, an incognito page has no site storage and reads no cache (the web
 * view sets that), and the shared cache is emptied after the last incognito page and at the next
 * start after a kill. Its cookies are the shared ones, which are never cleared.
 *
 * Every call is for the main thread; files are read and written on [scope].
 */
@Singleton
class IncognitoWebProfile @Inject constructor(
  @ApplicationContext private val context: Context,
  private val api: WebProfileApi,
  debugHooks: Optional<DebugHooks>,
  @ApplicationScope private val scope: CoroutineScope,
) {
  private val hooks = DebugHooks.of(debugHooks)
  private val main = Handler(Looper.getMainLooper())
  private val openViews: MutableSet<WebView> = Collections.newSetFromMap(IdentityHashMap())
  private var attachedThisProcess = false
  private var deleteTried = false
  private var pendingClear: Runnable? = null

  @Volatile
  private var markerWritten = false

  /** Whether incognito pages get their own profile on this phone. */
  val supported: Boolean by lazy {
    val multi = api.profilesSupported() && !hooks.webProfilesOff(context)
    // A debug log line with no address; the device checks read it.
    Timber.d("Web profiles: multi=%b delete=%b", multi, multi && api.deleteBrowsingDataSupported())
    multi
  }

  /**
   * Called for an incognito page right after its WebView is made, before any other use of [view].
   * Gives it the incognito profile where there is one, then calls [onReady], where the page may
   * load. [onReady] may run after this returns, once the marker is written.
   */
  @MainThread
  fun attach(view: WebView, onReady: () -> Unit) {
    pendingClear?.let(main::removeCallbacks)
    pendingClear = null
    attachedThisProcess = true
    openViews += view
    if (!supported) {
      writeMarker(SHARED)
      onReady()
      return
    }
    var clearFirst = false
    if (!deleteTried) {
      deleteTried = true
      // A profile left by the last session goes before its first use in this process.
      clearFirst = try {
        api.deleteProfile(PROFILE_NAME)
        false
      } catch (e: IllegalStateException) {
        Timber.w(e, "Incognito profile could not be deleted; clearing it")
        true
      }
    }
    api.useProfile(view, PROFILE_NAME)
    val ready = {
      if (clearFirst) api.clearProfile(PROFILE_NAME, onReady) else onReady()
    }
    if (markerWritten) {
      ready()
    } else {
      // The marker is on disk before the page loads, so a kill at any point leaves it.
      scope.launch {
        writeMarkerNow(PROFILE)
        main.post(ready)
      }
    }
  }

  /**
   * Called for an attached page before its WebView is destroyed. After the last incognito page,
   * its data is deleted; a page attached before that runs (a page built again after its renderer
   * stopped) keeps the session.
   */
  @MainThread
  fun release(view: WebView) {
    if (!openViews.remove(view) || openViews.isNotEmpty()) return
    if (!supported || !api.deleteBrowsingDataSupported()) {
      // The cache is not part of the older profile clear, and without profiles it is the shared one.
      view.clearCache(true)
    }
    if (!supported) return
    val clear = Runnable {
      pendingClear = null
      api.clearProfile(PROFILE_NAME) {}
    }
    pendingClear = clear
    main.post(clear)
  }

  /**
   * At the start of the app, when no page was opened yet: deletes the incognito profile, or the
   * shared cache, that a marker says the last session left.
   */
  @MainThread
  fun cleanUpAtStart() {
    if (attachedThisProcess) return
    scope.launch {
      val marker = markerFile()
      if (!marker.exists()) return@launch
      val kind = runCatching { marker.readText() }.getOrDefault(PROFILE)
      if (kind == SHARED) {
        File(context.cacheDir, WEB_VIEW_CACHE).deleteRecursively()
        marker.delete()
        return@launch
      }
      main.post {
        if (attachedThisProcess) return@post
        try {
          if (supported) api.deleteProfile(PROFILE_NAME)
          scope.launch { marker.delete() }
        } catch (e: IllegalStateException) {
          // Loaded after all: the marker stays for the next start.
          Timber.w(e, "Incognito profile could not be deleted at start")
        }
      }
    }
  }

  private fun writeMarker(kind: String) {
    if (markerWritten) return
    scope.launch { writeMarkerNow(kind) }
  }

  private fun writeMarkerNow(kind: String) {
    runCatching {
      val marker = markerFile()
      marker.parentFile?.mkdirs()
      marker.writeText(kind)
      markerWritten = true
    }.onFailure { Timber.e(it) }
  }

  @VisibleForTesting
  internal fun markerFile() = File(File(context.filesDir, MARKER_DIR), MARKER_NAME)

  companion object {
    const val PROFILE_NAME = "lynket-incognito"
    private const val MARKER_DIR = "web-profile"
    private const val MARKER_NAME = "incognito"
    @VisibleForTesting internal const val PROFILE = "profile"
    @VisibleForTesting internal const val SHARED = "shared"
    /** Where the WebView keeps its HTTP cache, under the app's cache folder. */
    @VisibleForTesting internal const val WEB_VIEW_CACHE = "WebView"
  }
}
