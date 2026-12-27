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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 * Every call is for the main thread; the marker is read, written and deleted on [scope], one
 * change after another.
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
  private val markerLock = Mutex()
  private var deleteTried = false
  private var pendingClear: Runnable? = null

  /** Whether an incognito page was opened in this process; the start clean-up then does nothing. */
  @Volatile
  private var attachedThisProcess = false

  /** Whether any page made a WebView in this process, so the shared cache may be in use. */
  @Volatile
  private var webViewMade = false

  @Volatile
  private var markerWritten = false

  /** Whether incognito pages get their own profile on this phone. */
  val supported: Boolean by lazy {
    // A WebView package that is missing or being updated answers with an exception: no profiles.
    val multi = runCatching { api.profilesSupported() && !hooks.webProfilesOff(context) }
      .onFailure { Timber.e(it, "Web profiles unknown") }
      .getOrDefault(false)
    // A debug log line with no address; the device checks read it.
    Timber.d("Web profiles: multi=%b delete=%b", multi, multi && api.deleteBrowsingDataSupported())
    multi
  }

  /** Called for every page, normal or incognito, when its WebView is made. */
  @MainThread
  fun webViewMade() {
    webViewMade = true
  }

  /**
   * Called for an incognito page right after its WebView is made, before any other use of [view].
   * Gives it the incognito profile where there is one, then calls [onReady], where the page may
   * load. [onReady] may run after this returns, once the marker is written; it does not run when
   * [view] was released before that. When the profile cannot be given, [view] loads nothing and
   * [onFailed] runs.
   */
  @MainThread
  fun attach(view: WebView, onFailed: () -> Unit = {}, onReady: () -> Unit) {
    pendingClear?.let(main::removeCallbacks)
    pendingClear = null
    attachedThisProcess = true
    webViewMade = true
    openViews += view
    if (!supported) {
      writeMarker(SHARED) {}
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
      } catch (e: Exception) {
        Timber.w(e, "Incognito profile could not be deleted; clearing it")
        true
      }
    }
    try {
      api.useProfile(view, PROFILE_NAME)
    } catch (e: Exception) {
      // The page would load into the normal profile: it loads nothing instead.
      Timber.e(e, "Incognito profile could not be used")
      openViews -= view
      onFailed()
      return
    }
    val ready = ready@{
      // A page closed while its marker was written loads nothing into its destroyed view.
      if (view !in openViews) return@ready
      if (clearFirst) api.clearProfile(PROFILE_NAME) { if (view in openViews) onReady() } else onReady()
    }
    if (markerWritten) {
      ready()
    } else {
      // The marker is on disk before the page loads, so a kill at any point leaves it.
      writeMarker(PROFILE) { main.post(ready) }
    }
  }

  /**
   * Called for an attached page before its WebView is destroyed. After the last incognito page,
   * its data is deleted. With [keepSession], a page is about to be built again (its renderer
   * stopped): the data stays until [REBUILD_GRACE_MS] pass, and the page that attaches before
   * that keeps the session. The grace only ends a session that nothing came back to.
   */
  @MainThread
  fun release(view: WebView, keepSession: Boolean = false) {
    if (!openViews.remove(view) || openViews.isNotEmpty()) return
    if (!supported || !api.deleteBrowsingDataSupported()) {
      // The cache is not part of the older profile clear, and without profiles it is the shared one.
      view.clearCache(true)
    }
    if (!supported) return
    val clear = Runnable {
      pendingClear = null
      runCatching { api.clearProfile(PROFILE_NAME) {} }.onFailure { Timber.e(it, "Incognito profile could not be cleared") }
    }
    pendingClear?.let(main::removeCallbacks)
    pendingClear = clear
    // A page built again attaches after the work already queued, so an immediate clear would run first.
    if (keepSession) main.postDelayed(clear, REBUILD_GRACE_MS) else main.post(clear)
  }

  /**
   * At the start of the app, when no page was opened yet: deletes the incognito profile, or the
   * shared cache, that a marker says the last session left.
   */
  @MainThread
  fun cleanUpAtStart() {
    if (attachedThisProcess) return
    scope.launch {
      markerLock.withLock {
        val marker = markerFile()
        if (!marker.exists()) return@launch
        val kind = runCatching { marker.readText() }.getOrDefault(PROFILE)
        if (kind == SHARED) {
          // A page using the shared cache keeps it; the marker then stays for the next start.
          if (webViewMade) return@launch
          WEB_VIEW_CACHES.forEach { File(context.cacheDir, it).deleteRecursively() }
          deleteMarkerLocked()
          return@launch
        }
      }
      main.post {
        if (attachedThisProcess) return@post
        // With profiles off or unknown in this process the profile stays, and so does its marker.
        if (!supported) return@post
        try {
          api.deleteProfile(PROFILE_NAME)
          scope.launch { markerLock.withLock { deleteMarkerLocked() } }
        } catch (e: Exception) {
          // Loaded after all, or the WebView is missing or updating: the marker stays for the next start.
          Timber.w(e, "Incognito profile could not be deleted at start")
        }
      }
    }
  }

  /** Deletes the marker unless an incognito page opened since, whose marker must stay. */
  private fun deleteMarkerLocked() {
    if (attachedThisProcess) return
    markerFile().delete()
    markerWritten = false
  }

  private fun writeMarker(kind: String, then: () -> Unit) {
    scope.launch {
      markerLock.withLock {
        if (!markerWritten) {
          runCatching {
            val marker = markerFile()
            marker.parentFile?.mkdirs()
            marker.writeText(kind)
            markerWritten = true
          }.onFailure { Timber.e(it) }
        }
      }
      then()
    }
  }

  @VisibleForTesting
  internal fun markerFile() = File(File(context.filesDir, MARKER_DIR), MARKER_NAME)

  companion object {
    const val PROFILE_NAME = "lynket-incognito"

    /** How long the session of a page waits for the page built again after its renderer stopped. */
    @VisibleForTesting internal const val REBUILD_GRACE_MS = 15_000L
    private const val MARKER_DIR = "web-profile"
    private const val MARKER_NAME = "incognito"
    @VisibleForTesting internal const val PROFILE = "profile"
    @VisibleForTesting internal const val SHARED = "shared"

    /**
     * Where the WebView keeps its HTTP cache under the app's cache folder: current WebViews use
     * `WebView`, older ones `org.chromium.android_webview`.
     */
    @VisibleForTesting internal val WEB_VIEW_CACHES = listOf("WebView", "org.chromium.android_webview")
  }
}
