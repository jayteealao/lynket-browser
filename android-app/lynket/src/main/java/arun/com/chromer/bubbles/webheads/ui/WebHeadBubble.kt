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

package arun.com.chromer.bubbles.webheads.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import arun.com.chromer.R
import arun.com.chromer.bubbles.webheads.motion.PageState
import arun.com.chromer.bubbles.webheads.motion.WebHeadMotion
import arun.com.chromer.bubbles.webheads.motion.WebHeadState
import arun.com.chromer.util.Utils
import arun.com.chromer.ui.theme.readableContentColor
import kotlinx.coroutines.delay

/** What a head forwards from the finger; positions are raw screen coordinates. */
interface WebHeadGestures {
  fun onDown(head: WebHeadState, raw: Offset)
  fun onMove(head: WebHeadState, raw: Offset)
  fun onUp(head: WebHeadState, velocity: Offset, raw: Offset, tap: Boolean)
  fun onLongPress(head: WebHeadState)

  /** Opens the page without a touch: screen readers, switch access and keyboards. */
  fun onOpen(head: WebHeadState) {}

  /** Shows the list of heads without a touch, from any head: screen readers, switch access and keyboards. */
  fun onShowList(head: WebHeadState) = onLongPress(head)

  /** Closes the head without dragging it to the trash. */
  fun onClose(head: WebHeadState) {}

  /**
   * The system took the touch over (a back swipe, a window that took the focus): the finger is
   * gone, but nothing was tapped, flung or dropped on the trash.
   */
  fun onCancel(head: WebHeadState) {}
}

const val WEB_HEAD_TEST_TAG = "web_head"

/** How long a head stays a live region after its page finishes, so a screen reader says the finish once. */
internal const val PAGE_CHANGE_ANNOUNCE_MS = 2_000L

/**
 * A web head: a circle with a primary ring, the favicon or the first letter of the site on the
 * site colour, and a count badge on the side towards the screen. [headSize] is 56 dp, or 48 dp for
 * the small size setting; the window around it has room for the badge and the shadow. Screen
 * readers hear the page state in words too ("loading", "loaded", "page did not load"), so the ring
 * and the fade are never the only sign of it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WebHeadBubble(
  head: WebHeadState,
  headSize: Dp,
  gestures: WebHeadGestures?,
  modifier: Modifier = Modifier,
) {
  val inset = WebHeadMotion.HEAD_WINDOW_INSET_DP.dp
  val stateWord = when (head.pageState) {
    PageState.Loading -> R.string.web_head_state_loading
    PageState.Loaded -> R.string.web_head_state_loaded
    PageState.Failed -> R.string.web_head_state_failed
    PageState.Unknown -> null
  }
  val label = head.website.safeLabel()
  val description = if (stateWord != null) {
    stringResource(R.string.web_head_content_description_with_state, label, head.stackPosition, head.badgeCount, stringResource(stateWord))
  } else {
    stringResource(R.string.web_head_content_description, label, head.stackPosition, head.badgeCount)
  }
  // The model marks a finish; the head is a live region until it has said it once.
  LaunchedEffect(head, head.announcingFinish) {
    if (head.announcingFinish) {
      delay(PAGE_CHANGE_ANNOUNCE_MS)
      head.announcingFinish = false
    }
  }
  val announcing = head.announcingFinish
  val openLabel = stringResource(R.string.web_head_action_open)
  val listLabel = stringResource(R.string.web_head_action_list)
  val closeLabel = stringResource(R.string.web_head_action_close)
  val scaleTarget = when {
    head.shrinking -> 0f
    head.revealed -> 1f
    else -> 0f
  }
  // The animator duration scale of the window; 0 is the person's reduced motion setting.
  val motionScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
  // A new head starts from nothing and springs to its size; the window composes after the head is
  // revealed, so a state animation would start at its target and skip the entrance. With reduced
  // motion it shows at its size on its first frame.
  val scaleAnimation = remember(head) { Animatable(if (head.entrancePending && motionScale != 0f) 0f else scaleTarget) }
  LaunchedEffect(head, head.shrinking, head.revealed) {
    head.entrancePending = false
    scaleAnimation.animateTo(
      if (head.shrinking) 0f else if (head.revealed) 1f else 0f,
      if (head.shrinking) {
        tween(WebHeadMotion.CLOSE_ON_OPEN_MS.toInt())
      } else {
        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)
      },
    )
  }
  // Read only in the layers below, so a frame of the entrance redraws them and recomposes nothing.
  val scale by scaleAnimation.asState()
  val alpha by animateFloatAsState(if (head.shrinking) 0.5f else 1f, tween(WebHeadMotion.CLOSE_ON_OPEN_MS.toInt()), label = "headAlpha")
  val colours = MaterialTheme.colorScheme
  val fill by animateColorAsState(
    if (head.closing) colours.error else head.colour ?: colours.primary,
    tween(400, delayMillis = 100),
    label = "headFill",
  )
  val xRotation by animateFloatAsState(if (head.closing) 180f else 0f, tween(250), label = "closeRotation")

  val look = headLook(head.pageState, isFront = head.isMaster, reducedMotion = motionScale == 0f, closing = head.closing)
  val sweep by animateFloatAsState(
    targetValue = when (look.ring) {
      Ring.Arc -> RING_ARC_SWEEP
      Ring.Track -> 0f
      Ring.Solid -> 360f
    },
    // One curve in every direction, on the fill's clock, so a change mid-way turns back smoothly;
    // with reduced motion the window's scale of 0 makes it instant.
    animationSpec = tween(RING_CLOSE_MS, easing = RingEaseOut),
    label = "headRingSweep",
  )
  val fillAlpha by animateFloatAsState(
    if (look.faded) LOADING_FILL_ALPHA else 1f,
    tween(RING_CLOSE_MS, easing = RingEaseOut),
    label = "headFillAlpha",
  )
  // The border of today draws the ring at rest; the ring layer draws it only while it shows a state.
  // Derived, so a frame of the ring's close changes nothing here until the ring is whole.
  val currentLook by rememberUpdatedState(look)
  val ringAtRest by remember { derivedStateOf { currentLook.ring == Ring.Solid && sweep == 360f } }

  Box(
    modifier = modifier
      .size(headSize + inset * 2)
      .semantics {
        testTagsAsResourceId = true
        contentDescription = description
        // The head is a live region only just after its page finishes, so a screen reader says the
        // finish once; always on, it would also say every new title and every renumbering of the stack.
        if (announcing && !head.closing) liveRegion = LiveRegionMode.Polite
        // Every gesture has a non-drag way in: open, the list of heads, and close.
        if (gestures != null) {
          role = Role.Button
          onClick(label = openLabel) { gestures.onOpen(head); true }
          onLongClick(label = listLabel) { gestures.onShowList(head); true }
          customActions = listOf(CustomAccessibilityAction(closeLabel) { gestures.onClose(head); true })
        }
      }
      .testTag(WEB_HEAD_TEST_TAG)
      .then(if (gestures != null) Modifier.webHeadGestures(head, gestures) else Modifier),
  ) {
    Box(
      modifier = Modifier
        .align(Alignment.Center)
        .graphicsLayer {
          scaleX = scale
          scaleY = scale
          this.alpha = alpha
          transformOrigin = TransformOrigin(if (head.badgeOnLeft) 1f else 0f, 0.75f)
        }
        .size(headSize)
        .shadow(if (head.closing) 0.dp else 6.dp, CircleShape)
        .background(colours.surfaceContainerLowest, CircleShape)
        .then(if (ringAtRest) Modifier.border(RingStroke, if (head.closing) colours.error else colours.primary, CircleShape) else Modifier),
      contentAlignment = Alignment.Center,
    ) {
      // Only the fill fades while the page loads, and the favicon with it; the first letter stays
      // whole, in the colour that reads on the faded fill, so a loading head still names its site.
      val shownFill = fill.copy(alpha = fill.alpha * fillAlpha).compositeOver(colours.surfaceContainerLowest)
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(5.dp)
          .clip(CircleShape)
          .background(shownFill),
        contentAlignment = Alignment.Center,
      ) {
        HeadContent(head, headSize, shownFill, xRotation, faviconAlpha = { fillAlpha })
      }
      if (!ringAtRest) {
        HeadRing(
          look,
          sweep = { sweep },
          trackAlpha = { if (look.ring == Ring.Solid) ((360f - sweep) / (360f - RING_ARC_SWEEP)).coerceIn(0f, 1f) else 1f },
        )
      }
    }
    if (look.warning) {
      // The mark sits on the bottom corner of the head away from the badge, a little outside it.
      val markOffset = headSize / 2 - WARNING_MARK_DP.dp / 2 + 2.dp
      Surface(
        color = colours.surfaceContainerLowest,
        contentColor = colours.error,
        shape = CircleShape,
        shadowElevation = 1.dp,
        modifier = Modifier
          .align(Alignment.Center)
          .offset(x = if (head.badgeOnLeft) markOffset else -markOffset, y = markOffset)
          .graphicsLayer { scaleX = scale; scaleY = scale }
          .size(WARNING_MARK_DP.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(14.dp))
        }
      }
    }
    if (head.isMaster && !head.lockedToTrash && !head.closing) {
      Surface(
        color = colours.tertiary,
        contentColor = colours.onTertiary,
        shape = CircleShape,
        modifier = Modifier
          .align(if (head.badgeOnLeft) Alignment.TopStart else Alignment.TopEnd)
          .graphicsLayer { scaleX = scale; scaleY = scale },
      ) {
        Text(
          text = head.badgeCount.toString(),
          // Figures of one width, so the badge keeps its size as the count changes.
          style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
          modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
      }
    }
  }
}

/** The size of the warning mark on a head whose page did not load. */
private const val WARNING_MARK_DP = 20

/** The favicon, the first letter of the site, or the close cross of a head closing to the trash. */
@Composable
private fun HeadContent(head: WebHeadState, headSize: Dp, fill: Color, xRotation: Float, faviconAlpha: () -> Float) {
  val colours = MaterialTheme.colorScheme
  val favicon = head.favicon
  when {
    head.closing -> Icon(
      Icons.Filled.Close,
      contentDescription = null,
      tint = colours.onError,
      modifier = Modifier.size(18.dp).rotate(xRotation),
    )
    favicon != null -> Image(
      bitmap = favicon,
      contentDescription = null,
      contentScale = ContentScale.Crop,
      modifier = Modifier
        .size(headSize - 10.dp)
        .graphicsLayer { alpha = faviconAlpha() }
        .background(colours.surfaceContainerLowest),
    )
    else -> Text(
      text = Utils.getFirstLetter(head.url),
      color = fill.readableContentColor(),
      fontSize = if (headSize >= WebHeadMotion.HEAD_DP.dp) 22.sp else 18.sp,
      fontWeight = FontWeight.SemiBold,
    )
  }
}

private fun PointerEvent.raw(fallback: Offset): Offset =
  motionEvent?.let { Offset(it.rawX, it.rawY) } ?: fallback

/** Raw-position drag, tap and long press for the master head. */
private fun Modifier.webHeadGestures(head: WebHeadState, gestures: WebHeadGestures): Modifier =
  pointerInput(head) {
    awaitEachGesture {
      val down = awaitFirstDown(requireUnconsumed = false)
      val start = currentEvent.raw(down.position)
      val tracker = VelocityTracker()
      tracker.addPosition(down.uptimeMillis, start)
      gestures.onDown(head, start)
      var last = start
      var moved = false
      var longPressed = false
      while (true) {
        val waitFor = viewConfiguration.longPressTimeoutMillis - (currentEvent.changes.first().uptimeMillis - down.uptimeMillis)
        val event = if (!moved && !longPressed && waitFor > 0) {
          withTimeoutOrNull(waitFor) { awaitPointerEvent() }
        } else if (!moved && !longPressed) {
          null
        } else {
          awaitPointerEvent()
        }
        if (event == null) {
          longPressed = true
          gestures.onLongPress(head)
          continue
        }
        val change = event.changes.firstOrNull { it.id == down.id } ?: break
        last = event.raw(last)
        tracker.addPosition(change.uptimeMillis, last)
        if (!change.pressed) {
          // Compose hands a cancelled touch (the system took it over) over as an up that is
          // already consumed; a real lift is not consumed before this handler.
          if (change.isConsumed) {
            gestures.onCancel(head)
          } else {
            val v = tracker.calculateVelocity()
            gestures.onUp(head, Offset(v.x, v.y), last, tap = !moved && !longPressed)
          }
          change.consume()
          break
        }
        if ((last - start).getDistance() > viewConfiguration.touchSlop) moved = true
        gestures.onMove(head, last)
        change.consume()
      }
    }
  }
