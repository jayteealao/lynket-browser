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

import android.app.DownloadManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import arun.com.chromer.R
import arun.com.chromer.di.hilt.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/**
 * The downloads of one web page screen: the ones that wait for storage access (Android 7 to 9,
 * asked for once for all of them), kept across a recreation without their cookies, and the hand-off
 * of a download to the system's downloads.
 */
class PageDownloads @Inject constructor(
  @ApplicationContext private val context: Context,
  @ApplicationScope private val scope: CoroutineScope,
  private val hosts: DownloadHostCheck,
) {
  private val held = mutableListOf<PageDownload>()

  /** Keeps [download] until [takeHeld]; returns whether another one was already waiting (a prompt is open). */
  internal fun hold(download: PageDownload): Boolean {
    val asking = held.isNotEmpty()
    held += download
    return asking
  }

  /** The downloads that waited, which no longer wait. */
  internal fun takeHeld(): List<PageDownload> = held.toList().also { held.clear() }

  /** Writes the waiting downloads, without their cookies, to [out]. */
  internal fun saveTo(out: Bundle) {
    if (held.isEmpty()) return
    out.putStringArrayList(
      KEY_HELD,
      ArrayList(held.flatMap { listOf(it.url, it.userAgent.orEmpty(), it.contentDisposition.orEmpty(), it.mimeType.orEmpty()) }),
    )
  }

  /** Reads the downloads that [saveTo] wrote. */
  internal fun restoreFrom(saved: Bundle?) {
    saved?.getStringArrayList(KEY_HELD)?.chunked(4)?.forEach { (address, agent, disposition, type) ->
      held += PageDownload(address, agent.ifEmpty { null }, disposition.ifEmpty { null }, type.ifEmpty { null }, cookies = null)
    }
  }

  /**
   * Hands [download] to the system's downloads off the main thread (the request makes the folder
   * and the system writes its list), on the app's scope, so a page that closes at once still
   * downloads. The page's cookies go only with a request that stays on its host: the system sends
   * a request's headers again on each redirect. The message says whether it started.
   */
  internal fun enqueue(download: PageDownload) {
    scope.launch {
      val started = runCatching {
        val cookies = download.cookies?.takeIf {
          runCatching { hosts.staysOnHost(download.url, download.userAgent, it) }.getOrDefault(false)
        }
        val request = with(download) { downloadRequest(url, userAgent, contentDisposition, mimeType, cookies) }!!
        context.getSystemService(DownloadManager::class.java)!!.enqueue(request)
      }.onFailure { Timber.e(it, "Download refused") }.isSuccess
      val message = if (started) {
        context.getString(R.string.web_view_download_started, with(download) { fileName(url, contentDisposition, mimeType) })
      } else {
        context.getString(R.string.web_view_download_failed)
      }
      withContext(Dispatchers.Main) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }
  }

  private companion object {
    const val KEY_HELD = "web_view_pending_downloads"
  }
}
