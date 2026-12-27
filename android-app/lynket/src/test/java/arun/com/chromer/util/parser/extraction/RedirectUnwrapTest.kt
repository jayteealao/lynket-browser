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

package arun.com.chromer.util.parser.extraction

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** A Facebook or Google redirect link is unwrapped to its whole target, and never fails. */
class RedirectUnwrapTest {

  private fun unwrap(url: String): String = PageUrl.parse(url)!!.resolveRedirects().toString()

  @Test
  fun aTargetWithItsOwnAmpersandIsKeptWhole() {
    val url = "https://l.facebook.com/l.php?u=https%3A%2F%2Fsite.com%2Fp%3Fx%3D1%26id%3D7&h=AT0"

    assertThat(unwrap(url)).isEqualTo("https://site.com/p?x=1&id=7")
  }

  @Test
  fun aGoogleLinkThatNamesItsTargetUrlIsUnwrapped() {
    assertThat(unwrap("https://www.google.com/url?sa=t&url=https%3A%2F%2Fsite.com%2Fa")).isEqualTo("https://site.com/a")
  }

  @Test
  fun aGoogleLinkWithAnEmptyQOrSearchWordsInQUsesUrl() {
    assertThat(unwrap("https://www.google.com/url?sa=t&rct=j&q=&esrc=s&url=https%3A%2F%2Fsite.com%2Fa&usg=x"))
      .isEqualTo("https://site.com/a")
    assertThat(unwrap("https://www.google.com/url?q=kotlin+flows&url=https%3A%2F%2Fsite.com%2Fc"))
      .isEqualTo("https://site.com/c")
  }

  @Test
  fun aPartWithoutAnEqualsSignIsSkipped() {
    assertThat(unwrap("https://www.google.com/url?flag&q=https%3A%2F%2Fsite.com%2Fb")).isEqualTo("https://site.com/b")
  }

  @Test
  fun aRedirectLinkWithoutATargetIsKept() {
    assertThat(unwrap("https://www.google.com/url?sa=t")).isEqualTo("https://www.google.com/url?sa=t")
    assertThat(unwrap("https://www.google.com/url")).isEqualTo("https://www.google.com/url")
    assertThat(unwrap("https://l.facebook.com/l.php")).isEqualTo("https://l.facebook.com/l.php")
  }

  @Test
  fun aTargetThatIsNotAWebAddressIsNotUsed() {
    assertThat(unwrap("https://l.facebook.com/l.php?u=intent%3A%2F%2Fscan%2F%23Intent%3Bend"))
      .isEqualTo("https://l.facebook.com/l.php?u=intent%3A%2F%2Fscan%2F%23Intent%3Bend")
    assertThat(unwrap("https://www.google.com/url?q=file%3A%2F%2F%2Fetc%2Fhosts"))
      .isEqualTo("https://www.google.com/url?q=file%3A%2F%2F%2Fetc%2Fhosts")
  }

  @Test
  fun anAddressWithABrokenEscapeIsNotAPageAddress() {
    // parse gives null for it, so it is never unwrapped; the app reads it as a page without details.
    assertThat(PageUrl.parse("https://www.google.com/url?q=%E0%A4%A")).isNull()
  }

  @Test
  fun aTargetThatIsNotAValidAddressKeepsTheLink() {
    // The target decodes to an address with a space and a bar, which a URI cannot hold.
    val url = "https://l.facebook.com/l.php?u=https%3A%2F%2Fsite.com%2Fa%20b%7C&h=AT0"

    assertThat(unwrap(url)).isEqualTo(url)
  }

  @Test
  fun theRecordedRedirectResultsStayTheSame() {
    assertThat(unwrap("https://www.google.com/url?q=https://example.com/news/story&sa=D"))
      .isEqualTo("https://example.com/news/story")
    assertThat(unwrap("https://l.facebook.com/l.php?u=https%3A%2F%2Fexample.com%2Fpost%3Fid%3D7&h=AT0"))
      .isEqualTo("https://example.com/post?id=7")
  }
}
