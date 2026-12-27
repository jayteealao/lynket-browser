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

package arun.com.chromer.data.website.model

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.data.database.entity.WebsiteEntity
import arun.com.chromer.data.database.entity.themeColorInt
import arun.com.chromer.data.webarticle.model.WebArticle
import arun.com.chromer.shared.Constants.NO_COLOR
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A page's theme colour is read as CSS writes it, the same way by each kind of stored page. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class CssColorTest {

  private val expected: Map<String?, Int> = mapOf(
    "#000" to 0xFF000000.toInt(),
    "#0B6E4F" to 0xFF0B6E4F.toInt(),
    " #0b6e4f " to 0xFF0B6E4F.toInt(),
    "#11223380" to 0xFF112233.toInt(),
    "#1238" to 0xFF112233.toInt(),
    "rgb(255, 0, 0)" to 0xFFFF0000.toInt(),
    "rgb(255 0 0)" to 0xFFFF0000.toInt(),
    "rgba(0,0,255,0.5)" to 0xFF0000FF.toInt(),
    "rgb(0 0 255 / 50%)" to 0xFF0000FF.toInt(),
    "rgb(100%, 0%, 0%)" to 0xFFFF0000.toInt(),
    "red" to 0xFFFF0000.toInt(),
    // CSS values, where Android's own names differ.
    "green" to 0xFF008000.toInt(),
    "Gray" to 0xFF808080.toInt(),
    "lightgrey" to 0xFFD3D3D3.toInt(),
    // White is kept apart from "no colour", which is the number of opaque white.
    "#fff" to 0xFFFFFFFE.toInt(),
    "#FFFFFF" to 0xFFFFFFFE.toInt(),
    "white" to 0xFFFFFFFE.toInt(),
    // Not colours.
    "" to NO_COLOR,
    null to NO_COLOR,
    "#12" to NO_COLOR,
    "rgb(a,b,c)" to NO_COLOR,
    "hsl(0, 100%, 50%)" to NO_COLOR,
    "notacolour" to NO_COLOR,
    // Fully transparent colours show nothing, so they are no colour.
    "transparent" to NO_COLOR,
    "#0000" to NO_COLOR,
    "#00000000" to NO_COLOR,
    "rgba(0,0,0,0)" to NO_COLOR,
  )

  @Test
  fun aWebsiteReadsItsThemeColourAsCss() {
    for ((value, colour) in expected) {
      val website = Website().apply { themeColor = value }
      assertWithMessage("Website theme colour %s", value).that(website.themeColor()).isEqualTo(colour)
    }
  }

  @Test
  fun anArticleReadsItsThemeColourAsCss() {
    for ((value, colour) in expected) {
      val article = WebArticle().apply { themeColor = value ?: "" }
      assertWithMessage("WebArticle theme colour %s", value).that(article.themeColor()).isEqualTo(colour)
    }
  }

  @Test
  fun aStoredWebsiteReadsItsThemeColourAsCss() {
    for ((value, colour) in expected) {
      val entity = WebsiteEntity(url = "https://example.com/", themeColor = value, createdAt = 0L)
      assertWithMessage("WebsiteEntity theme colour %s", value).that(entity.themeColorInt()).isEqualTo(colour)
    }
  }
}
