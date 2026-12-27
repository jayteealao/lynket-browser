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

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import javax.inject.Inject

/**
 * Tells whether a download may carry a site's cookies. The system's downloads send a request's
 * headers again on every redirect, so a cookie meant for one site would reach any other host the
 * address redirects to.
 */
interface DownloadHostCheck {
  /** Whether the request for [url] stays on its own host over https. Blocks: call it off the main thread. */
  fun staysOnHost(url: String, userAgent: String?, cookies: String): Boolean
}

/** JVM tests replace the network check with a fake. */
@Module
@InstallIn(SingletonComponent::class)
abstract class DownloadHostCheckModule {
  @Binds
  abstract fun downloadHostCheck(check: RedirectProbe): DownloadHostCheck
}

/**
 * Follows the redirects of [url] by hand with a HEAD request, up to [MAX_HOPS] hops, and says
 * whether each one stays on the host over https. Anything that goes wrong counts as no.
 */
class RedirectProbe @Inject constructor() : DownloadHostCheck {
  override fun staysOnHost(url: String, userAgent: String?, cookies: String): Boolean {
    var current = url
    repeat(MAX_HOPS) {
      if (!current.startsWith("https://", ignoreCase = true)) return false
      val connection = try {
        (URL(current).openConnection() as HttpURLConnection).apply {
          instanceFollowRedirects = false
          requestMethod = "HEAD"
          connectTimeout = TIMEOUT_MS
          readTimeout = TIMEOUT_MS
          userAgent?.let { setRequestProperty("User-Agent", it) }
          setRequestProperty("Cookie", cookies)
        }
      } catch (e: Exception) {
        return false
      }
      try {
        val code = connection.responseCode
        if (code !in 300..399) return true
        val next = sameHostTarget(current, connection.getHeaderField("Location")) ?: return false
        current = next
      } catch (e: Exception) {
        return false
      } finally {
        connection.disconnect()
      }
    }
    // Too many redirects to follow: the cookie is not sent.
    return false
  }

  private companion object {
    const val MAX_HOPS = 5
    const val TIMEOUT_MS = 5_000
  }
}

/**
 * Where a redirect from [from] to [location] leads, when it stays on the same host over https;
 * otherwise null.
 */
internal fun sameHostTarget(from: String, location: String?): String? {
  if (location.isNullOrBlank()) return null
  return try {
    val base = URI(from)
    val target = base.resolve(location.trim())
    val sameHost = target.host != null && target.host.equals(base.host, ignoreCase = true)
    val https = target.scheme.equals("https", ignoreCase = true)
    target.toString().takeIf { sameHost && https }
  } catch (e: Exception) {
    null
  }
}
