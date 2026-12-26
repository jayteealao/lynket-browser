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

package arun.com.chromer.browsing.shareintercept

/** Tells a shared link of another kind (mail, phone, a file, an app) from plain text. */
internal object SharedText {

  private val SCHEME_AND_REST = Regex("^([A-Za-z][A-Za-z0-9+.-]*):(\\S*)$")

  /** Schemes that name something other than a web page, even without `//`. */
  private val NON_WEB_SCHEMES = setOf(
    "mailto", "tel", "sms", "smsto", "geo", "market", "intent", "content", "file",
    "javascript", "data", "blob", "about",
  )

  private val WEB_SCHEMES = setOf("http", "https")

  /**
   * True when [text] is one link that is not a web link: a single token whose scheme is followed
   * by `//`, or whose scheme is one of the non-web schemes. Other `word:text`, such as
   * `note:hello`, is plain text and is searched.
   */
  fun isNonWebLink(text: String): Boolean {
    val match = SCHEME_AND_REST.matchEntire(text.trim()) ?: return false
    val scheme = match.groupValues[1].lowercase()
    if (scheme in WEB_SCHEMES) return false
    return match.groupValues[2].startsWith("//") || scheme in NON_WEB_SCHEMES
  }

  /** The scheme of [text], for a log line that must not hold the whole address. */
  fun schemeOf(text: String): String? = SCHEME_AND_REST.matchEntire(text.trim())?.groupValues?.get(1)
}
