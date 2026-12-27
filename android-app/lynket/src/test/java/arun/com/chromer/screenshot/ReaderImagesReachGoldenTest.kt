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

package arun.com.chromer.screenshot

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.browsing.article.ReaderState
import arun.com.chromer.browsing.menu.BrowsingScreen
import arun.com.chromer.browsing.menu.browsingBottomBarItems
import arun.com.chromer.shared.Privacy
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.browsing.BrowsingBottomBar
import arun.com.chromer.ui.navigation.LinkErrorScreen
import arun.com.chromer.ui.reader.IMAGE_MAX_SCALE
import arun.com.chromer.ui.reader.ImageViewerScreen
import arun.com.chromer.ui.reader.ImageZoom
import arun.com.chromer.ui.reader.ReaderScreen
import arun.com.chromer.ui.reader.installMarkedImage
import arun.com.chromer.ui.reader.readerMenu
import arun.com.chromer.ui.reader.resetMarkedImage
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the reader, the link error, the bottom bars and the image viewer in a short window
 * and at 200 % text, where every control must stay reachable and every label whole. Record with
 * `./gradlew :lynket:recordRoborazziDebug --tests arun.com.chromer.screenshot.ReaderImagesReachGoldenTest`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w411dp-h320dp")
class ReaderImagesReachGoldenTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val context = ApplicationProvider.getApplicationContext<Application>()
  private val text = { id: Int -> context.getString(id) }

  @After
  fun reset() = resetMarkedImage()

  private fun show(fontScale: Float = 1f, theme: ThemeMode = ThemeMode.Light, content: @Composable () -> Unit) {
    composeRule.setContent {
      val density = LocalDensity.current.density
      CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
        ChromerTheme(themeMode = theme) { content() }
      }
    }
    composeRule.waitForIdle()
  }

  @Composable
  private fun ReaderError() = ReaderScreen(
    state = ReaderState.Error,
    menuItems = readerMenu(text),
    bottomBarItems = browsingBottomBarItems(BrowsingScreen.Article, true, text),
    textSizeIncrement = 0,
    savedTextSizeIncrement = 0,
    accent = MaterialTheme.colorScheme.primary,
    onClose = {},
    onMenuItem = {},
    onRetry = {},
    onOpenInBrowser = {},
    onImage = {},
    onKeyword = {},
    onTextSizeChange = {},
    onSaveTextSize = {},
    privacy = Privacy.Normal,
  )

  /** The reader's error at 200 % text in a short window, scrolled to its end: both buttons above the bar. */
  @Test
  fun readerError_short_largeFont() {
    show(fontScale = 2f) { ReaderError() }
    repeat(4) { composeRule.onNodeWithTag("reader-error").performTouchInput { swipeUp(startY = centerY, endY = top) } }
    composeRule.waitForIdle()
    composeRule.onRoot().captureRoboImage()
  }

  /** The reader's error in a phone held sideways: the picture leaves, the buttons stay. */
  @Test
  @Config(qualifiers = "w891dp-h411dp")
  fun readerError_landscape() {
    show { ReaderError() }
    composeRule.onRoot().captureRoboImage()
  }

  /** A link that is not a web address, 2 000 characters long, at 200 % text in a short window. */
  @Test
  fun linkError_longAddress_short_largeFont() {
    show(fontScale = 2f) { LinkErrorScreen(url = "intent://" + "a-very-long-part-of-an-address/".repeat(66), onBack = {}) }
    composeRule.onRoot().captureRoboImage()
  }

  @Test
  @Config(qualifiers = "w360dp-h200dp")
  fun readerBottomBar_largeFont() {
    show(fontScale = 2f) {
      BrowsingBottomBar(browsingBottomBarItems(BrowsingScreen.Article, true, text), MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurfaceVariant, onItem = {})
    }
    composeRule.onRoot().captureRoboImage()
  }

  @Test
  @Config(qualifiers = "w360dp-h200dp")
  fun webViewBottomBar_largeFont() {
    show(fontScale = 2f) {
      BrowsingBottomBar(browsingBottomBarItems(BrowsingScreen.WebView, true, text), MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurfaceVariant, onItem = {})
    }
    composeRule.onRoot().captureRoboImage()
  }

  private fun showImage(width: Int, height: Int, zoom: ImageZoom) {
    installMarkedImage(context, width, height)
    show(theme = ThemeMode.Dark) {
      ImageViewerScreen("https://example.com/marked.png", privacy = Privacy.Normal, onClose = {}, onShare = {}, zoom = zoom)
    }
    composeRule.waitUntil(5_000) { zoom.size.height > 0 && zoom.content.height != zoom.size.height.toFloat() }
    composeRule.waitForIdle()
  }

  /** A tall picture at 1x, panned to its end: its blue foot is on screen. */
  @Test
  @Config(qualifiers = "w360dp-h640dp")
  fun imageViewer_tall_scrolledToEnd() {
    showImage(400, 2000, ImageZoom())
    repeat(2) { composeRule.onNodeWithTag("image").performTouchInput { swipeUp() } }
    composeRule.waitForIdle()
    composeRule.onRoot().captureRoboImage()
  }

  /** A wide picture at 3x, swiped far down: it stays across the middle of the screen. */
  @Test
  @Config(qualifiers = "w360dp-h640dp")
  fun imageViewer_wide_zoomed() {
    showImage(400, 100, ImageZoom(IMAGE_MAX_SCALE))
    repeat(3) { composeRule.onNodeWithTag("image-zoomed").performTouchInput { swipeDown() } }
    composeRule.waitForIdle()
    composeRule.onRoot().captureRoboImage()
  }
}
