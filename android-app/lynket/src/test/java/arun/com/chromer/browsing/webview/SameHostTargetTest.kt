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

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** A download keeps its cookies only through redirects that stay on the host over https. */
class SameHostTargetTest {
  private val from = "https://a.example/dl?token=1"

  @Test
  fun aRelativeRedirectStaysOnTheHost() {
    assertThat(sameHostTarget(from, "/file.zip")).isEqualTo("https://a.example/file.zip")
  }

  @Test
  fun anAbsoluteRedirectOnTheSameHostStays() {
    assertThat(sameHostTarget(from, "https://A.example/other")).isEqualTo("https://A.example/other")
  }

  @Test
  fun aRedirectToAnotherHostLeaves() {
    assertThat(sameHostTarget(from, "https://cdn.other.example/file")).isNull()
  }

  @Test
  fun aRedirectToCleartextLeaves() {
    assertThat(sameHostTarget(from, "http://a.example/file")).isNull()
  }

  @Test
  fun aMissingOrBrokenLocationLeaves() {
    assertThat(sameHostTarget(from, null)).isNull()
    assertThat(sameHostTarget(from, " ")).isNull()
    assertThat(sameHostTarget(from, "https://[broken")).isNull()
  }
}
