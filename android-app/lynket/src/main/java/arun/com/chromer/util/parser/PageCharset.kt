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

package arun.com.chromer.util.parser

import java.nio.charset.Charset

/**
 * The charset of a page, picked in the order a browser uses: a byte order mark, then the
 * `charset` of the `Content-Type` header, then a `<meta>` charset near the start of the page, then
 * UTF-8. A name that is unknown here falls through to the next rule, so the result is always a
 * charset this platform can decode.
 */
internal object PageCharset {

  /** How much of the start of a page is searched for a `<meta>` charset. */
  const val SNIFF_BYTES = 4096

  private val META_CHARSET =
    Regex("""<meta[^>]*?charset\s*=\s*["']?\s*([A-Za-z0-9._:\-]+)""", RegexOption.IGNORE_CASE)

  /**
   * Labels that browsers decode as windows-1252, a superset of them that also has curly quotes and
   * the euro sign (the WHATWG Encoding standard).
   */
  private val WINDOWS_1252_LABELS = setOf(
    "iso-8859-1", "iso8859-1", "iso_8859-1", "iso88591", "iso_8859-1:1987", "latin1", "l1",
    "us-ascii", "ascii", "cp819", "ibm819", "iso-ir-100", "csisolatin1", "x-cp1252", "cp1252",
  )

  /**
   * @param contentType the `Content-Type` header of the answer, or null
   * @param firstBytes the first bytes of the body, at most [SNIFF_BYTES] of them
   */
  fun of(contentType: String?, firstBytes: ByteArray): Charset =
    byteOrderMark(firstBytes)
      ?: headerCharset(contentType)
      ?: metaCharset(firstBytes)
      ?: Charsets.UTF_8

  private fun byteOrderMark(bytes: ByteArray): Charset? {
    fun startsWith(vararg mark: Int) =
      bytes.size >= mark.size && mark.indices.all { bytes[it].toInt() and 0xFF == mark[it] }
    return when {
      startsWith(0xEF, 0xBB, 0xBF) -> Charsets.UTF_8
      startsWith(0xFE, 0xFF) -> Charsets.UTF_16BE
      startsWith(0xFF, 0xFE) -> Charsets.UTF_16LE
      else -> null
    }
  }

  private fun headerCharset(contentType: String?): Charset? = contentType
    ?.split(';')
    ?.drop(1)
    ?.map { it.trim() }
    ?.firstOrNull { it.startsWith("charset=", ignoreCase = true) }
    ?.substring("charset=".length)
    ?.let(::charsetFor)

  private fun metaCharset(bytes: ByteArray): Charset? {
    val start = String(bytes, 0, minOf(bytes.size, SNIFF_BYTES), Charsets.ISO_8859_1)
    val name = META_CHARSET.find(start)?.groupValues?.get(1) ?: return null
    // A page that is read as bytes cannot be UTF-16 by its own meta tag: HTML reads that as UTF-8.
    if (name.trim().lowercase().startsWith("utf-16")) return Charsets.UTF_8
    return charsetFor(name)
  }

  private fun charsetFor(label: String): Charset? {
    val name = label.trim().trim('"', '\'').trim().lowercase()
    if (name.isEmpty()) return null
    val browserName = if (name in WINDOWS_1252_LABELS) "windows-1252" else name
    return try {
      Charset.forName(browserName)
    } catch (e: IllegalArgumentException) {
      // IllegalCharsetNameException and UnsupportedCharsetException are both of this type.
      null
    }
  }
}
