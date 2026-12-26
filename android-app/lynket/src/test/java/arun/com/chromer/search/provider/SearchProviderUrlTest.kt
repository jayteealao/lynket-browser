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

package arun.com.chromer.search.provider

import android.app.Application
import android.net.Uri
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The search engine gets the typed text unchanged, and a web address opens as it is. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SearchProviderUrlTest {

  private val duckDuckGo = SearchProvider(
    name = SearchProviders.DUCKDUCKGO,
    iconUri = Uri.EMPTY,
    searchUrlPrefix = "https://duckduckgo.com/?q=",
  )

  private val texts = listOf("M&M colours", "c++", "c# tutorial", "100% cotton", "a=b?c", "naïve café", "kotlin flows")

  @Test
  fun googleGetsTheTextUnchanged() {
    for (text in texts) {
      val url = SearchProviders.GOOGLE_SEARCH_PROVIDER.getSearchUrl(text)
      assertThat(Uri.parse(url).getQueryParameter("q")).isEqualTo(text)
    }
  }

  @Test
  fun duckDuckGoGetsTheTextUnchanged() {
    for (text in texts) {
      assertThat(Uri.parse(duckDuckGo.getSearchUrl(text)).getQueryParameter("q")).isEqualTo(text)
    }
  }

  @Test
  fun aSpaceStaysAPlus() {
    assertThat(SearchProviders.GOOGLE_SEARCH_PROVIDER.getSearchUrl("kotlin flows"))
      .isEqualTo("https://www.google.com/search?q=kotlin+flows")
  }

  @Test
  fun webAddressesOpenAsTheyAre() {
    assertThat(SearchProviders.GOOGLE_SEARCH_PROVIDER.getSearchUrl("https://example.com/a?b=c"))
      .isEqualTo("https://example.com/a?b=c")
    assertThat(SearchProviders.GOOGLE_SEARCH_PROVIDER.getSearchUrl("example.com")).isEqualTo("http://example.com")
  }
}
