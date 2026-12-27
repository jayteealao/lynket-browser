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
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The letter drawn for a page without an icon is a whole, right character. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class FirstLetterTest {

  @Test
  fun aTitleThatStartsWithAnEmojiGivesTheLetterOfItsFirstWord() {
    assertThat(Utils.getFirstLetter("\uD83C\uDF89 Party time")).isEqualTo("P")
  }

  @Test
  fun anEmojiAloneIsGivenWhole() {
    assertThat(Utils.getFirstLetter("\uD83C\uDF89")).isEqualTo("\uD83C\uDF89")
  }

  @Test
  fun onlyAWwwLabelIsSkippedInAHost() {
    assertThat(Utils.getFirstLetter("https://wwwexample.org/")).isEqualTo("w")
    assertThat(Utils.getFirstLetter("https://www.example.org/")).isEqualTo("e")
    assertThat(Utils.getFirstLetter("https://WWW.example.org/")).isEqualTo("e")
    assertThat(Utils.getFirstLetter("https://example.org/")).isEqualTo("e")
  }

  @Test
  fun aTitleGivesItsFirstLetter() {
    assertThat(Utils.getFirstLetter("Örebro news")).isEqualTo("Ö")
  }

  @Test
  fun nothingGivesX() {
    assertThat(Utils.getFirstLetter(null)).isEqualTo("X")
    assertThat(Utils.getFirstLetter("")).isEqualTo("X")
  }
}
