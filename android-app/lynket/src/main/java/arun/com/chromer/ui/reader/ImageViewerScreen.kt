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

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.animateZoomBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import arun.com.chromer.R
import arun.com.chromer.shared.Privacy
import arun.com.chromer.util.image.rememberImageModel
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import kotlinx.coroutines.launch
import kotlin.math.max

const val IMAGE_MIN_SCALE = 1f
const val IMAGE_MAX_SCALE = 3f
const val IMAGE_DOUBLE_TAP_SCALE = 1.75f

/**
 * Zoom and pan of the image viewer: pinch from 1x to 3x, pan inside the drawn image, double tap
 * between 1x and 1.75x. The image is drawn fitted to the width, so a tall image is taller than the
 * window and pans at 1x; the pan stops where an edge of the image meets the edge of the window, so
 * every part can be reached and none is lost off screen.
 */
class ImageZoom(scale: Float = IMAGE_MIN_SCALE, offset: Offset = Offset.Zero) {
  var scale by mutableFloatStateOf(scale)
    private set
  var offset by mutableStateOf(offset)
    private set

  /** The viewer's size in px. A new size (a rotation, a resize) keeps the pan inside the new limits. */
  var size: IntSize = IntSize.Zero
    set(value) {
      if (field == value) return
      field = value
      if (contentKnown) offset = clamp(offset)
    }

  /** Height over width of the image, once it is known; NaN before. */
  private var aspect by mutableFloatStateOf(Float.NaN)

  private val contentKnown: Boolean get() = !aspect.isNaN() && size.width > 0 && size.height > 0

  /**
   * The size of the image as drawn at 1x, in px: the viewer's width and the image's height at that
   * width. Before the image is known it is the viewer's size.
   */
  val content: Size
    get() = if (contentKnown) Size(size.width.toFloat(), size.width * aspect) else Size(size.width.toFloat(), size.height.toFloat())

  val zoomed: Boolean get() = scale > IMAGE_MIN_SCALE

  /** How far the image may move from the centre on each axis at the current scale, in px. */
  private val maxX: Float get() = max(0f, (content.width * scale - size.width) / 2f)
  private val maxY: Float get() = max(0f, (content.height * scale - size.height) / 2f)

  /** True when some of the image is out of view, so a drag can bring it in. */
  val canPan: Boolean get() = maxX > 0f || maxY > 0f

  /**
   * Takes the [intrinsic] size of the loaded image, fitted to the viewer's width, and keeps the
   * pan inside it. An unknown, empty or endless size changes nothing.
   */
  fun fitContent(intrinsic: Size) {
    if (!intrinsic.isSpecified) return
    val ratio = intrinsic.height / intrinsic.width
    if (!ratio.isFinite() || ratio <= 0f) return
    aspect = ratio
    if (contentKnown) offset = clamp(offset)
  }

  /** Zooms about the viewer's centre and pans by [pan] px. */
  fun transform(zoomChange: Float, pan: Offset) = transform(Offset.Unspecified, zoomChange, pan)

  /**
   * Zooms by [zoomChange] about [centroid] (in the viewer's px, from its top left), so the point of
   * the image under it stays under it, then pans by [pan] px. An unspecified centroid zooms about
   * the centre.
   */
  fun transform(centroid: Offset, zoomChange: Float, pan: Offset) {
    val newScale = (scale * zoomChange).coerceIn(IMAGE_MIN_SCALE, IMAGE_MAX_SCALE)
    val moved = if (centroid.isSpecified) {
      val focus = centroid - Offset(size.width / 2f, size.height / 2f)
      focus - (focus - offset) * (newScale / scale)
    } else {
      offset
    }
    scale = newScale
    offset = clamp(moved + pan)
  }

  fun toggle() {
    scale = doubleTapTarget()
    offset = clamp(offset)
  }

  /** The scale a double tap goes to: back to 1x when zoomed, else 1.75x. */
  fun doubleTapTarget(): Float = if (zoomed) IMAGE_MIN_SCALE else IMAGE_DOUBLE_TAP_SCALE

  /** The zoom change that takes the current scale to [doubleTapTarget]. */
  fun doubleTapFactor(): Float = doubleTapTarget() / scale

  /**
   * Ends an animated zoom exactly on [target]: the animation multiplies many small changes, so it
   * can stop a hair away, and a scale of 1.0000001 would still count as zoomed.
   */
  fun settleScale(target: Float) {
    scale = target.coerceIn(IMAGE_MIN_SCALE, IMAGE_MAX_SCALE)
    offset = clamp(offset)
  }

  private fun clamp(value: Offset): Offset {
    val x = maxX
    val y = maxY
    return Offset(value.x.coerceIn(-x, x), value.y.coerceIn(-y, y))
  }
}

/**
 * The image viewer: the image fitted to the width on the theme's surface, Close and Share at the top
 * on dark round plates (readable over any picture),
 * a "Pinch to zoom" hint at the bottom until the first zoom, and a message when the image cannot
 * be loaded.
 */
@Composable
fun ImageViewerScreen(
  url: String,
  privacy: Privacy,
  onClose: () -> Unit,
  onShare: () -> Unit,
  modifier: Modifier = Modifier,
  zoom: ImageZoom = rememberSaveable(saver = imageZoomSaver) { ImageZoom() },
) {
  // Recomposes when zoomed flips, not on every pinch frame.
  val zoomed by remember(zoom) { derivedStateOf { zoom.zoomed } }
  var hintSeen by rememberSaveable { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  // The point under the fingers stays under them while they pinch.
  val transformState = rememberTransformableState { centroid, zoomChange, pan, _ ->
    zoom.transform(centroid, zoomChange, pan)
    if (zoom.zoomed) hintSeen = true
  }
  Surface(color = MaterialTheme.colorScheme.surface, modifier = modifier.fillMaxSize().testTag("image-viewer")) {
    Box(Modifier.fillMaxSize()) {
      val zoomIn = stringResource(R.string.image_zoom_in)
      val zoomOut = stringResource(R.string.image_zoom_out)
      SubcomposeAsyncImage(
        model = rememberImageModel(url, privacy),
        contentDescription = stringResource(R.string.reader_article_image),
        contentScale = ContentScale.FillWidth,
        // A tall image draws past the viewer's edges, so its ends can be panned into view.
        clipToBounds = false,
        modifier = Modifier
          .fillMaxSize()
          .onSizeChanged { zoom.size = it }
          .pointerInput(Unit) {
            // A double tap zooms smoothly in toward the tapped point, or back out to 1x. A pinch
            // during the animation takes over from it where it is.
            detectTapGestures(onDoubleTap = { tap ->
              hintSeen = true
              // The target and the change are both taken at the tap, so the animation and the
              // settle agree even when two double taps come close together.
              val target = zoom.doubleTapTarget()
              val factor = target / zoom.scale
              scope.launch {
                transformState.animateZoomBy(factor, DoubleTapZoomSpring, centroid = tap)
                zoom.settleScale(target)
              }
            })
          }
          .transformable(transformState, canPan = { zoom.canPan })
          // Zoom without a two-finger gesture: screen readers, switch access and keyboards.
          .semantics {
            customActions = listOf(
              CustomAccessibilityAction(zoomIn) { zoom.transform(ZOOM_STEP, Offset.Zero); hintSeen = true; true },
              CustomAccessibilityAction(zoomOut) { zoom.transform(1f / ZOOM_STEP, Offset.Zero); true },
            )
          }
          .graphicsLayer {
            scaleX = zoom.scale
            scaleY = zoom.scale
            translationX = zoom.offset.x
            translationY = zoom.offset.y
          }
          .testTag(if (zoomed) "image-zoomed" else "image"),
      ) {
        val state by painter.state.collectAsState()
        when (state) {
          is AsyncImagePainter.State.Error -> Column(
            Modifier.fillMaxSize().testTag("image-error"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            Icon(Icons.Outlined.BrokenImage, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(48.dp))
            Text(
              stringResource(R.string.image_load_failed),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(top = 12.dp),
            )
          }
          is AsyncImagePainter.State.Success -> {
            val intrinsic = painter.intrinsicSize
            LaunchedEffect(intrinsic) { zoom.fitContent(intrinsic) }
            SubcomposeAsyncImageContent()
          }
          else -> SubcomposeAsyncImageContent()
        }
      }
      Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        val overImage = IconButtonDefaults.iconButtonColors(containerColor = ImageControlPlate, contentColor = Color.White)
        IconButton(onClick = onClose, colors = overImage, modifier = Modifier.testTag("image-close")) {
          Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.close))
        }
        IconButton(onClick = onShare, colors = overImage, modifier = Modifier.testTag("image-share")) {
          Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.share))
        }
      }
      if (!hintSeen) {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(bottom = 24.dp)
            .testTag("image-hint"),
        ) {
          Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.ZoomIn, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Text(
              stringResource(R.string.pinch_to_zoom),
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(start = 8.dp),
            )
          }
        }
      }
    }
  }
}

/**
 * The plate behind Close and Share: white on 60 % black stays above 3:1 over a white, a black or
 * any other picture.
 */
private val ImageControlPlate = Color.Black.copy(alpha = 0.6f)

internal val imageZoomSaver = androidx.compose.runtime.saveable.Saver<ImageZoom, List<Float>>(
  save = { listOf(it.scale, it.offset.x, it.offset.y) },
  restore = { ImageZoom(it[0], Offset(it[1], it[2])) },
)

/** The double tap zoom: no bounce, at the stiffness of the reader's drag return. */
private val DoubleTapZoomSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

/** One zoom in or out step of the accessibility actions. */
private const val ZOOM_STEP = 1.5f
