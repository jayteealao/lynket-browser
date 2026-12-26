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

package arun.com.chromer.util

import android.app.Application
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Long runs of punctuation and long links are handled at once, and only web links are found:
 * a `word:text` or a link of another scheme is no web address.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FindUrlsHostileTextTest {

  @Test(timeout = 2000)
  fun dotsAfterALinkAreNotPartOfIt() {
    assertThat(Utils.findURLs("http://a.com/" + ".".repeat(40) + " ")).containsExactly("http://a.com/")
  }

  @Test(timeout = 2000)
  fun exclamationMarksAfterALinkAreNotPartOfIt() {
    assertThat(Utils.findURLs("http://a.com/x" + "!".repeat(40))).containsExactly("http://a.com/x")
  }

  @Test(timeout = 2000)
  fun questionMarksAfterAWwwAddressAreNotPartOfIt() {
    assertThat(Utils.findURLs("www.a.com" + "?".repeat(40))).containsExactly("http://www.a.com")
  }

  @Test(timeout = 2000)
  fun aLongRunOfPunctuationHasNoLink() {
    assertThat(Utils.findURLs(".,;:!?".repeat(834))).isEmpty()
    assertThat(Utils.findURLs(".,;:!?".repeat(8_334))).isEmpty()
  }

  @Test(timeout = 2000)
  fun aLinkFollowedByALongRunOfPunctuationIsFoundWithoutIt() {
    assertThat(Utils.findURLs("see http://a.com/x" + ".,;:!?".repeat(834) + " end"))
      .containsExactly("http://a.com/x")
  }

  @Test(timeout = 2000)
  fun aVeryLongLinkIsFoundWhole() {
    val link = "https://example.com/?q=" + "a".repeat(20_000)

    assertThat(Utils.findURLs("open $link now")).containsExactly(link)
  }

  @Test(timeout = 2000)
  fun manyShortWordsWithDotsHaveNoLink() {
    assertThat(Utils.findURLs("a.".repeat(25_000))).isEmpty()
  }

  @Test(timeout = 2000)
  fun manyOpenBracketsDoNotStall() {
    assertThat(Utils.findURLs("(".repeat(20_000))).isEmpty()
    assertThat(Utils.findURLs("http://a.com/" + "(".repeat(20_000))).containsExactly("http://a.com/")
    val nested = "http://a.com/" + "(a)".repeat(5_000)
    assertThat(Utils.findURLs(nested)).containsExactly(nested)
  }

  @Test
  fun wordsWithAColonAreNoLink() {
    assertThat(Utils.findURLs("note:hello")).isEmpty()
    assertThat(Utils.findURLs("Reminder:buy milk")).isEmpty()
  }

  @Test
  fun otherSchemesAreNoWebLink() {
    assertThat(Utils.findURLs("mailto:bob@example.com")).isEmpty()
    assertThat(Utils.findURLs("tel:5551234")).isEmpty()
    assertThat(Utils.findURLs("see mailto:bob@example.com")).isEmpty()
  }

  @Test
  fun anAddressInsideAnotherSchemeIsNoWebLink() {
    assertThat(Utils.findURLs("ftp://a.com/x")).isEmpty()
    assertThat(Utils.findURLs("content://com.example.app/x")).isEmpty()
    assertThat(Utils.findURLs("mailto:bob@example.com/x")).isEmpty()
  }

  @Test
  fun aPortStaysWithItsHost() {
    assertThat(Utils.findURLs("example.com:8080/x")).containsExactly("http://example.com:8080/x")
  }
}
