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
import org.jsoup.Jsoup
import org.junit.Test

/** Counting matches in page text takes no stack per match, so a text with very many does not crash. */
class CountMatchesTest {

  @Test(timeout = 10_000)
  fun aTextWithVeryManyMatchesIsCounted() {
    assertThat(countMatches("px".repeat(300_000), "px")).isEqualTo(300_000)
  }

  @Test(timeout = 10_000)
  fun anArticleWithVeryManyMatchesIsRead() {
    // The extractor counts matches in the text of a block's child paragraphs, so the paragraph
    // sits inside a block for its text to be counted.
    val page = Jsoup.parse("<html><body><div><p>" + "px ".repeat(300_000) + "</p></div></body></html>")

    ArticleExtractor.with("https://example.com/a", page).extractMetadata().extractContent()
  }

  @Test
  fun matchesAreCountedWithoutOverlap() {
    assertThat(countMatches("a-ad-ad", "ad")).isEqualTo(2)
    assertThat(countMatches("aaaa", "aa")).isEqualTo(2)
    assertThat(countMatches("", "ad")).isEqualTo(0)
    assertThat(countMatches("abc", "")).isEqualTo(0)
  }
}
