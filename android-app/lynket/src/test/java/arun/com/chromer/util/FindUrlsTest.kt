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

/** The ordinary addresses that shared and copied text turns into links. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FindUrlsTest {

  @Test
  fun aFullAddressIsFoundAsItIs() {
    assertThat(Utils.findURLs("https://example.com/a?b=c")).containsExactly("https://example.com/a?b=c")
  }

  @Test
  fun aTrailingDotIsNotPartOfTheLink() {
    assertThat(Utils.findURLs("see http://example.com/path.")).containsExactly("http://example.com/path")
  }

  @Test
  fun aWwwAddressGetsAWebScheme() {
    assertThat(Utils.findURLs("www.example.com/x")).containsExactly("http://www.example.com/x")
  }

  @Test
  fun aBareDomainWithAPathGetsAWebScheme() {
    assertThat(Utils.findURLs("example.org/page")).containsExactly("http://example.org/page")
  }

  @Test
  fun bracketsInsideTheAddressAreKept() {
    assertThat(Utils.findURLs("https://en.wikipedia.org/wiki/Foo_(bar)"))
      .containsExactly("https://en.wikipedia.org/wiki/Foo_(bar)")
  }

  @Test
  fun twoLinksAreFoundInOrder() {
    assertThat(Utils.findURLs("first https://a.example.com/one then http://b.example.org/two ok"))
      .containsExactly("https://a.example.com/one", "http://b.example.org/two")
      .inOrder()
  }

  @Test
  fun aLinkInBracketsLeavesTheBracketOut() {
    assertThat(Utils.findURLs("(see https://a.com/x)")).containsExactly("https://a.com/x")
  }

  @Test
  fun aLocalAddressWithAPortIsALink() {
    assertThat(Utils.findURLs("localhost:8080/x")).containsExactly("http://localhost:8080/x")
    assertThat(Utils.findURLs("http://localhost:8080/x")).containsExactly("http://localhost:8080/x")
  }

  @Test
  fun plainWordsHaveNoLink() {
    assertThat(Utils.findURLs("just words")).isEmpty()
  }

  @Test
  fun noTextHasNoLink() {
    assertThat(Utils.findURLs(null)).isEmpty()
  }
}
