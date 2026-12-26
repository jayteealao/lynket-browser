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

package arun.com.chromer.util.image

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.browsing.article.ReaderState
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.components.SiteAvatar
import arun.com.chromer.ui.reader.ImageViewerScreen
import arun.com.chromer.ui.reader.ReaderScreen
import arun.com.chromer.ui.reader.readerMenu
import arun.com.chromer.ui.reader.sampleReaderArticle
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.intercept.Interceptor
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Collections

/**
 * The images of an incognito tab, head row, article header and image viewer are asked for with the
 * disk cache off; the same images of a normal page keep the disk cache.
 */
@OptIn(DelicateCoilApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class IncognitoImagesTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val context = ApplicationProvider.getApplicationContext<Application>()
  private val requests: MutableList<ImageRequest> = Collections.synchronizedList(mutableListOf())

  @Before
  fun recordImageRequests() {
    SingletonImageLoader.setUnsafe(
      ImageLoader.Builder(context)
        .components {
          add(Interceptor { chain ->
            requests += chain.request
            ErrorResult(null, chain.request, IllegalStateException("not loaded in tests"))
          })
        }
        .build()
    )
  }

  @After
  fun resetImageLoader() = SingletonImageLoader.reset()

  private fun show(incognito: Boolean?, content: @Composable () -> Unit) {
    composeRule.setContent {
      ChromerTheme(themeMode = ThemeMode.Light) {
        if (incognito == null) content() else CompositionLocalProvider(LocalIncognitoImages provides incognito, content = content)
      }
    }
    composeRule.waitUntil(5_000) { requests.isNotEmpty() }
  }

  private fun policies() = requests.map { it.diskCachePolicy }.distinct()

  @Test
  fun anIncognitoRowAvatarSkipsTheDiskCache() {
    show(incognito = null) { SiteAvatar("Example", "https://example.com/favicon.png", incognito = true) }

    assertThat(policies()).containsExactly(CachePolicy.DISABLED)
  }

  @Test
  fun aNormalRowAvatarKeepsTheDiskCache() {
    show(incognito = null) { SiteAvatar("Example", "https://example.com/favicon.png", incognito = false) }

    assertThat(policies()).containsExactly(CachePolicy.ENABLED)
  }

  @Test
  fun anAvatarInsideAnIncognitoScreenSkipsTheDiskCache() {
    show(incognito = true) { SiteAvatar("Example", "https://example.com/favicon.png") }

    assertThat(policies()).containsExactly(CachePolicy.DISABLED)
  }

  @Composable
  private fun Reader() {
    val text = { id: Int -> context.getString(id) }
    ReaderScreen(
      state = ReaderState.Content(sampleReaderArticle().copy(imageUrl = "https://example.com/header.png")),
      menuItems = readerMenu(text),
      bottomBarItems = emptyList(),
      textSizeIncrement = 0,
      savedTextSizeIncrement = 0,
      accent = Color(0xFF3F51B5),
      onClose = {},
      onMenuItem = {},
      onRetry = {},
      onOpenInBrowser = {},
      onImage = {},
      onKeyword = {},
      onTextSizeChange = {},
      onSaveTextSize = {},
    )
  }

  @Test
  fun anIncognitoArticleHeaderSkipsTheDiskCache() {
    show(incognito = true) { Reader() }

    assertThat(policies()).containsExactly(CachePolicy.DISABLED)
  }

  @Test
  fun aNormalArticleHeaderKeepsTheDiskCache() {
    show(incognito = null) { Reader() }

    assertThat(policies()).containsExactly(CachePolicy.ENABLED)
  }

  @Test
  fun anIncognitoImageInTheViewerSkipsTheDiskCache() {
    show(incognito = true) { ImageViewerScreen("https://example.com/photo.png", onClose = {}, onShare = {}) }

    assertThat(policies()).containsExactly(CachePolicy.DISABLED)
  }

  @Test
  fun aNormalImageInTheViewerKeepsTheDiskCache() {
    show(incognito = null) { ImageViewerScreen("https://example.com/photo.png", onClose = {}, onShare = {}) }

    assertThat(policies()).containsExactly(CachePolicy.ENABLED)
  }
}
