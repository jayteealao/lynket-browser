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
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil

/** A file a page offered, as the page described it. */
internal class PageDownload(
  val url: String,
  val userAgent: String?,
  val contentDisposition: String?,
  val mimeType: String?,
  val cookies: String?,
)

/** Whether the system can fetch [url]: `blob:` and `data:` addresses live only inside the page. */
internal fun downloadable(url: String): Boolean = url.substringBefore(':', "").lowercase().let { it == "http" || it == "https" }

/** The name a download is saved under, from its address, its disposition header and its type. */
internal fun fileName(url: String, contentDisposition: String?, mimeType: String?): String =
  URLUtil.guessFileName(url, contentDisposition, mimeType)

/**
 * The system download of a file a page offers: saved in Downloads under [fileName], with a
 * notification when it is done, sent with the page's user agent and [cookies]. Null for an address
 * the system cannot fetch (`blob:` and `data:` live only inside the page).
 */
internal fun downloadRequest(
  url: String,
  userAgent: String?,
  contentDisposition: String?,
  mimeType: String?,
  cookies: String?,
): DownloadManager.Request? {
  if (!downloadable(url)) return null
  val name = fileName(url, contentDisposition, mimeType)
  return DownloadManager.Request(Uri.parse(url)).apply {
    mimeType?.takeIf { it.isNotBlank() }?.let(::setMimeType)
    userAgent?.takeIf { it.isNotBlank() }?.let { addRequestHeader("User-Agent", it) }
    cookies?.takeIf { it.isNotBlank() }?.let { addRequestHeader("Cookie", it) }
    setTitle(name)
    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
  }
}
