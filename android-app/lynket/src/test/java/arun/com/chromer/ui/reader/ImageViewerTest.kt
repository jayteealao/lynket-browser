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

package arun.com.chromer.ui.reader

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.shared.Privacy
import arun.com.chromer.ui.accessibility.AccessibilityChecksRule
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The image viewer: pinch and double-tap zoom, the hint, Close and Share. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ImageViewerTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule(order = 99)
  val accessibilityChecks = AccessibilityChecksRule(composeRule)

  private val events = mutableListOf<String>()

  private fun show() {
    composeRule.setContent {
      ChromerTheme(themeMode = ThemeMode.Dark) {
        ImageViewerScreen("file:///nowhere.png", onClose = { events += "close" }, onShare = { events += "share" }, privacy = Privacy.Normal)
      }
    }
  }

  @Test
  fun closeShareAndTheHintShow() {
    show()
    composeRule.onNodeWithText("Pinch to zoom").assertIsDisplayed()
    composeRule.onNodeWithTag("image-close").performClick()
    composeRule.onNodeWithTag("image-share").performClick()
    assertThat(events).containsExactly("close", "share").inOrder()
  }

  @Test
  fun doubleTapZoomsInAndOut() {
    show()
    composeRule.onNodeWithTag("image").performTouchInput { doubleClick() }
    composeRule.onNodeWithTag("image-zoomed").assertExists()
    composeRule.onNodeWithTag("image-hint").assertDoesNotExist()
    composeRule.onNodeWithTag("image-zoomed").performTouchInput { doubleClick() }
    composeRule.onNodeWithTag("image").assertExists()
  }

  @Test
  fun pinchZoomsIn() {
    show()
    composeRule.onNodeWithTag("image").performTouchInput {
      pinch(center - Offset(20f, 0f), center - Offset(200f, 0f), center + Offset(20f, 0f), center + Offset(200f, 0f))
    }
    composeRule.onNodeWithTag("image-zoomed").assertExists()
  }

  @Test
  fun zoomStaysInItsRangeAndPanStaysInsideTheImage() {
    val zoom = ImageZoom()
    zoom.size = androidx.compose.ui.unit.IntSize(1000, 500)
    zoom.transform(10f, Offset(5_000f, 5_000f))
    assertThat(zoom.scale).isEqualTo(IMAGE_MAX_SCALE)
    assertThat(zoom.offset).isEqualTo(Offset(1000f, 500f))
    zoom.transform(0.01f, Offset.Zero)
    assertThat(zoom.scale).isEqualTo(IMAGE_MIN_SCALE)
    assertThat(zoom.offset).isEqualTo(Offset.Zero)
    zoom.toggle()
    assertThat(zoom.scale).isEqualTo(IMAGE_DOUBLE_TAP_SCALE)
  }

  @Test
  fun aTallImagePansToBothEndsAt1x() {
    val zoom = ImageZoom()
    zoom.size = IntSize(1000, 2000)
    zoom.fitContent(Size(1000f, 3000f))
    assertThat(zoom.canPan).isTrue()
    zoom.transform(1f, Offset(0f, 5_000f))
    assertThat(zoom.offset).isEqualTo(Offset(0f, 500f))
    zoom.transform(1f, Offset(0f, -10_000f))
    assertThat(zoom.offset).isEqualTo(Offset(0f, -500f))
  }

  @Test
  fun aWideImageAt3xMovesOnlyAcross() {
    val zoom = ImageZoom()
    zoom.size = IntSize(1000, 2000)
    zoom.fitContent(Size(1000f, 250f))
    assertThat(zoom.canPan).isFalse()
    zoom.transform(3f, Offset(5_000f, 5_000f))
    assertThat(zoom.scale).isEqualTo(IMAGE_MAX_SCALE)
    assertThat(zoom.offset.x).isEqualTo(1000f)
    assertThat(zoom.offset.y).isZero()
    zoom.transform(1f, Offset(-10_000f, -5_000f))
    assertThat(zoom.offset.x).isEqualTo(-1000f)
    assertThat(zoom.offset.y).isZero()
  }

  @Test
  fun aZoomAboutAPointKeepsThatPointInPlace() {
    val zoom = ImageZoom()
    zoom.size = IntSize(1000, 2000)
    zoom.fitContent(Size(1000f, 3000f))
    val centroid = Offset(700f, 600f)
    val centre = Offset(500f, 1000f)
    fun pointUnder(at: Offset) = (at - centre - zoom.offset) / zoom.scale
    val before = pointUnder(centroid)
    zoom.transform(centroid, 2f, Offset.Zero)
    val after = pointUnder(centroid)
    assertThat(after.x).isWithin(0.5f).of(before.x)
    assertThat(after.y).isWithin(0.5f).of(before.y)
    zoom.transform(centroid, 1.2f, Offset.Zero)
    assertThat(pointUnder(centroid).x).isWithin(0.5f).of(before.x)
    assertThat(pointUnder(centroid).y).isWithin(0.5f).of(before.y)
  }

  @Test
  fun aNewWindowKeepsThePanInsideTheNewLimits() {
    val zoom = ImageZoom()
    zoom.size = IntSize(2000, 1000)
    zoom.fitContent(Size(2000f, 500f))
    zoom.transform(3f, Offset(10_000f, 0f))
    assertThat(zoom.offset.x).isEqualTo(2000f)
    zoom.size = IntSize(1000, 2000)
    // At 1000 px wide the image is 3000 px across at 3x, so it moves at most 1000 px each way.
    assertThat(zoom.offset.x).isEqualTo(1000f)
    assertThat(zoom.offset.y).isZero()
  }

  @Test
  fun aRestoredPanWaitsForTheImageBeforeItIsLimited() {
    // A tall image panned to its end, then the screen is made again from its saved state.
    val zoom = ImageZoom(IMAGE_MIN_SCALE, Offset(0f, 500f))
    zoom.size = IntSize(1000, 2000)
    assertThat(zoom.offset).isEqualTo(Offset(0f, 500f))
    zoom.fitContent(Size(1000f, 3000f))
    assertThat(zoom.offset).isEqualTo(Offset(0f, 500f))
  }

  @Test
  fun anUnknownImageSizeChangesNothing() {
    val zoom = ImageZoom(IMAGE_MIN_SCALE, Offset(0f, 300f))
    zoom.size = IntSize(1000, 2000)
    listOf(Size.Unspecified, Size.Zero, Size(Float.POSITIVE_INFINITY, 10f), Size(10f, Float.POSITIVE_INFINITY), Size(0f, 10f)).forEach {
      zoom.fitContent(it)
      assertThat(zoom.offset).isEqualTo(Offset(0f, 300f))
      assertThat(zoom.content).isEqualTo(Size(1000f, 2000f))
    }
  }

  @Test
  fun aDoubleTapAlwaysGoesTo1xOr175x() {
    val zoom = ImageZoom()
    zoom.size = IntSize(1000, 2000)
    listOf(1f, 1.2f, 1.75f, 2.5f, 3f).forEach { start ->
      val at = ImageZoom(start)
      at.size = IntSize(1000, 2000)
      assertThat(at.doubleTapFactor() * at.scale).isAnyOf(IMAGE_MIN_SCALE, IMAGE_DOUBLE_TAP_SCALE)
    }
    zoom.transform(1.0000001f, Offset.Zero)
    zoom.settleScale(IMAGE_MIN_SCALE)
    assertThat(zoom.zoomed).isFalse()
  }

  private val context = ApplicationProvider.getApplicationContext<Application>()

  /** Marked pictures, read from the screen's pixels. */
  @After
  fun reset() = resetMarkedImage()

  private fun showMarked(width: Int, height: Int, zoom: ImageZoom = ImageZoom()): ImageZoom {
    installMarkedImage(context, width, height)
    composeRule.setContent {
      ChromerTheme(themeMode = ThemeMode.Dark) {
        ImageViewerScreen("https://example.com/marked.png", privacy = Privacy.Normal, onClose = {}, onShare = {}, zoom = zoom)
      }
    }
    // The picture is loaded once its height is known.
    composeRule.waitUntil(5_000) { zoom.size.height > 0 && zoom.content.height != zoom.size.height.toFloat() }
    composeRule.waitForIdle()
    return zoom
  }

  private fun pixel(x: Float, y: Float): Color = composeRule.onRoot().captureToImage().toPixelMap()[x.toInt(), y.toInt()]

  private val Color.isRed get() = red > 0.8f && green < 0.3f && blue < 0.3f
  private val Color.isBlue get() = blue > 0.8f && red < 0.3f && green < 0.3f
  private val Color.isGreen get() = green > 0.6f && red < 0.3f && blue < 0.3f
  private val Color.isWhite get() = red > 0.9f && green > 0.9f && blue > 0.9f

  private fun px(dp: Float) = with(composeRule.density) { dp.dp.toPx() }

  @Test
  @Config(qualifiers = "w360dp-h640dp")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun aTallImageShowsItsTopAndItsBottomAt1x() {
    showMarked(400, 2000)
    composeRule.onNodeWithTag("image").performTouchInput { swipeDown() }
    composeRule.waitForIdle()
    assertThat(pixel(px(180f), px(70f)).isRed).isTrue()
    repeat(2) { composeRule.onNodeWithTag("image").performTouchInput { swipeUp() } }
    composeRule.waitForIdle()
    assertThat(pixel(px(40f), px(625f)).isBlue).isTrue()
  }

  @Test
  @Config(qualifiers = "w360dp-h640dp")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun aWideImageZoomedIn3xStaysOnScreenWhenSwipedFarDown() {
    showMarked(400, 100, ImageZoom(IMAGE_MAX_SCALE))
    repeat(3) { composeRule.onNodeWithTag("image-zoomed").performTouchInput { swipeDown() } }
    composeRule.waitForIdle()
    // The middle of the picture's right half: white, where the dark surface would show if it had left.
    assertThat(pixel(px(270f), px(340f)).isWhite).isTrue()
  }

  @Test
  @Config(qualifiers = "w360dp-h640dp")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun aDoubleTapZoomsSmoothlyTowardTheTappedPoint() {
    val zoom = showMarked(400, 400)
    // The square picture fills the width and is centred: its green quarter is at the top left.
    val side = px(360f)
    val top = (px(640f) - side) / 2f
    val tap = Offset(side / 4f, top + side / 4f)
    assertThat(pixel(tap.x, tap.y).isGreen).isTrue()
    composeRule.mainClock.autoAdvance = false
    composeRule.onNodeWithTag("image").performTouchInput { doubleClick(tap) }
    var frames = 0
    while (zoom.scale == IMAGE_MIN_SCALE && frames < 10) {
      composeRule.mainClock.advanceTimeByFrame()
      frames++
    }
    composeRule.mainClock.advanceTimeByFrame()
    assertThat(zoom.scale).isGreaterThan(IMAGE_MIN_SCALE)
    assertThat(zoom.scale).isLessThan(IMAGE_DOUBLE_TAP_SCALE)
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    assertThat(zoom.scale).isEqualTo(IMAGE_DOUBLE_TAP_SCALE)
    assertThat(pixel(tap.x, tap.y).isGreen).isTrue()
    // Toward the tap, not the centre: the picture moved by the tap's distance from the centre
    // times the growth; the square cannot move up or down at this scale.
    val focusX = tap.x - side / 2f
    assertThat(zoom.offset.x).isWithin(1f).of(-focusX * (IMAGE_DOUBLE_TAP_SCALE - 1f))
    assertThat(zoom.offset.y).isZero()
  }

  @Test
  @Config(qualifiers = "w360dp-h640dp")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun doubleTapsGoInOutAndInAgainExactly() {
    val zoom = showMarked(400, 400)
    val node = composeRule.onNodeWithTag("image-viewer")
    node.performTouchInput { doubleClick(center) }
    composeRule.waitForIdle()
    assertThat(zoom.scale).isEqualTo(IMAGE_DOUBLE_TAP_SCALE)
    node.performTouchInput { doubleClick(center) }
    composeRule.waitForIdle()
    assertThat(zoom.scale).isEqualTo(IMAGE_MIN_SCALE)
    composeRule.onNodeWithTag("image").assertExists()
    node.performTouchInput { doubleClick(center) }
    composeRule.waitForIdle()
    assertThat(zoom.scale).isEqualTo(IMAGE_DOUBLE_TAP_SCALE)
  }

  @Test
  @Config(qualifiers = "w360dp-h640dp")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun aPinchDuringTheDoubleTapZoomTakesOver() {
    val zoom = showMarked(400, 400)
    composeRule.mainClock.autoAdvance = false
    composeRule.onNodeWithTag("image").performTouchInput { doubleClick(center) }
    repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
    // The zoom has started and is not done when the fingers come down.
    assertThat(zoom.scale).isGreaterThan(IMAGE_MIN_SCALE)
    assertThat(zoom.scale).isLessThan(IMAGE_DOUBLE_TAP_SCALE)
    // Two fingers that close in, while the zoom still runs, zoom all the way out; the double tap
    // must not finish at 1.75x after them.
    composeRule.onNodeWithTag("image-viewer").performTouchInput {
      pinch(center - Offset(width * 0.4f, 0f), center - Offset(5f, 0f), center + Offset(width * 0.4f, 0f), center + Offset(5f, 0f))
    }
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    assertThat(zoom.scale).isEqualTo(IMAGE_MIN_SCALE)
  }

  @Test
  @Config(qualifiers = "w360dp-h640dp")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun aPinchKeepsThePointUnderTheFingers() {
    val zoom = showMarked(400, 400)
    val side = px(360f)
    val top = (px(640f) - side) / 2f
    val at = Offset(side / 4f, top + side / 4f)
    composeRule.onNodeWithTag("image").performTouchInput {
      pinch(at - Offset(20f, 0f), at - Offset(100f, 0f), at + Offset(20f, 0f), at + Offset(100f, 0f))
    }
    composeRule.waitForIdle()
    assertThat(zoom.scale).isGreaterThan(IMAGE_MIN_SCALE)
    assertThat(pixel(at.x, at.y).isGreen).isTrue()
    // Across, the picture moved by the pinch point's distance from the centre times the growth.
    // Up and down, the square only gets room to move once it is taller than the window, so the
    // early part of the pinch is held at the edge: it moved toward the point, by no more than that.
    val focus = at - Offset(side / 2f, px(640f) / 2f)
    assertThat(zoom.offset.x).isWithin(2f).of(-focus.x * (zoom.scale - 1f))
    assertThat(zoom.offset.y).isGreaterThan(0f)
    assertThat(zoom.offset.y).isAtMost(-focus.y * (zoom.scale - 1f) + 2f)
  }
}
