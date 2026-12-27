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

import arun.com.chromer.browsing.article.articleBlocks
import arun.com.chromer.data.webarticle.hasReaderBlocks
import arun.com.chromer.data.webarticle.model.WebArticle
import com.google.common.truth.Truth.assertThat
import org.jsoup.Jsoup
import org.junit.Test

/** The stores' test for a readable article agrees with the reader's block list. */
class ReaderBlocksTest {

  private fun article(html: String) = WebArticle("https://example.com/a").apply {
    elements = Jsoup.parse(html).body().children()
  }

  @Test
  fun anArticleAgreesWithItsBlockListForEveryShapeOfElement() {
    listOf(
      "<p>Text</p>",
      "<p> </p>",
      "<img src='a.png'>",
      "<ul></ul>",
      "<ul><li> </li></ul>",
      "<ul><li>One</li></ul>",
      "<ol><li>One</li><li>Two</li></ol>",
      "<div>Plain</div>",
      "<p>\u00ad</p>",
      "<img src='a.png'><p>After the image</p>",
      "",
    ).forEach { html ->
      val article = article(html)
      assertThat(article.hasReaderBlocks()).isEqualTo(articleBlocks(article.elements!!).isNotEmpty())
    }
  }

  @Test
  fun anArticleWithoutElementsIsNotReadable() {
    assertThat(WebArticle("https://example.com/a").hasReaderBlocks()).isFalse()
  }
}
