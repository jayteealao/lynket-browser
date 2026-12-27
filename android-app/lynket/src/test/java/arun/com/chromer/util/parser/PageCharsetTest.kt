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

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.nio.charset.Charset

/** The charset of a page is picked as a browser picks it. */
class PageCharsetTest {

  private fun charsetOf(contentType: String?, page: String, bom: ByteArray = ByteArray(0)): String =
    PageCharset.of(contentType, bom + page.toByteArray(Charsets.ISO_8859_1)).name()

  @Test
  fun aMetaCharsetIsRead() {
    assertThat(charsetOf("text/html", "<html><head><meta charset=utf-8>")).isEqualTo("UTF-8")
  }

  @Test
  fun aPageThatNamesNoCharsetIsUtf8() {
    assertThat(charsetOf("text/html", "<html><head><title>x</title>")).isEqualTo("UTF-8")
    assertThat(charsetOf(null, "")).isEqualTo("UTF-8")
  }

  @Test
  fun theHeaderCharsetIsRead() {
    assertThat(charsetOf("text/html; charset=Shift_JIS", "<html>")).isEqualTo("Shift_JIS")
  }

  @Test
  fun theHeaderCharsetComesBeforeTheMetaCharset() {
    assertThat(charsetOf("text/html; charset=Shift_JIS", "<meta charset=\"utf-8\">")).isEqualTo("Shift_JIS")
  }

  @Test
  fun theHttpEquivFormOfTheMetaTagIsRead() {
    val page = """<meta http-equiv="Content-Type" content="text/html; charset=windows-1251">"""

    assertThat(charsetOf("text/html", page)).isEqualTo("windows-1251")
  }

  @Test
  fun aByteOrderMarkComesFirst() {
    val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    assertThat(charsetOf("text/html; charset=iso-8859-1", "<html>", utf8Bom)).isEqualTo("UTF-8")
  }

  @Test
  fun anUnknownHeaderCharsetFallsToTheNextRule() {
    assertThat(charsetOf("text/html; charset=no-such", "<meta charset='windows-1251'>")).isEqualTo("windows-1251")
    assertThat(charsetOf("text/html; charset=no-such", "<html>")).isEqualTo("UTF-8")
  }

  @Test
  fun aQuotedHeaderCharsetIsRead() {
    assertThat(charsetOf("text/html; charset=\"UTF-8\"", "<html>")).isEqualTo("UTF-8")
    assertThat(charsetOf("text/html;charset='Shift_JIS'", "<html>")).isEqualTo("Shift_JIS")
  }

  @Test
  fun latin1AndAsciiLabelsAreReadAsWindows1252() {
    assertThat(charsetOf("text/html; charset=ISO-8859-1", "<html>")).isEqualTo("windows-1252")
    assertThat(charsetOf("text/html", "<meta charset=\"us-ascii\">")).isEqualTo("windows-1252")
    assertThat(charsetOf("text/html; charset=latin1", "<html>")).isEqualTo("windows-1252")
    // The euro sign and curly quotes of windows-1252 come out right.
    val text = String(byteArrayOf(0x80.toByte(), 0x93.toByte()), Charset.forName(charsetOf("text/html; charset=iso-8859-1", "")))
    assertThat(text).isEqualTo("\u20ac\u201c")
  }

  @Test
  fun aMetaCharsetOfUtf16IsReadAsUtf8() {
    assertThat(charsetOf("text/html", "<meta charset=\"utf-16\">")).isEqualTo("UTF-8")
  }
}
