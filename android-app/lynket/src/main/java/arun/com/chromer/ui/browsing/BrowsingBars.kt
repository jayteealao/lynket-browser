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

package arun.com.chromer.ui.browsing

import kotlin.coroutines.cancellation.CancellationException
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import arun.com.chromer.R
import arun.com.chromer.browsing.menu.BrowsingMenuItem
import arun.com.chromer.browsing.menu.MenuPlacement
import arun.com.chromer.browsing.menu.BrowsingScreen
import arun.com.chromer.browsing.menu.browsingBottomBarItems
import arun.com.chromer.ui.theme.ChromerTheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview

/** The test tag of a menu or bottom-bar item: `menu-<id name>`, for example `menu-menu_share`. */
@Composable
fun menuTag(item: BrowsingMenuItem): String {
  val resources = LocalResources.current
  return remember(item.id, resources) { "menu-" + runCatching { resources.getResourceEntryName(item.id) }.getOrDefault(item.id.toString()) }
}

@Composable
private fun MenuItemIcon(item: BrowsingMenuItem, tint: Color, modifier: Modifier = Modifier) {
  when {
    item.appIcon != null -> Image(item.appIcon, contentDescription = null, modifier = modifier.size(24.dp))
    item.iconRes != null -> Icon(painterResource(item.iconRes), contentDescription = null, tint = tint, modifier = modifier.size(24.dp))
    item.id == R.id.menu_text_size -> Icon(Icons.Outlined.FormatSize, contentDescription = null, tint = tint, modifier = modifier)
  }
}

/**
 * The top-bar actions of the reader and the web view: the always and if-room items as icon
 * buttons in order, then the overflow menu with the other items in order.
 */
@Composable
fun RowScope.BrowsingTopBarActions(items: List<BrowsingMenuItem>, contentColour: Color, onItem: (BrowsingMenuItem) -> Unit) {
  items.filter { it.placement != MenuPlacement.Overflow }.forEach { item ->
    IconButton(onClick = { onItem(item) }, modifier = Modifier.testTag(menuTag(item))) {
      Box(Modifier.semantics { contentDescription = item.title }) { MenuItemIcon(item, contentColour) }
    }
  }
  val overflow = items.filter { it.placement == MenuPlacement.Overflow }
  if (overflow.isEmpty()) return
  var open by rememberSaveable { mutableStateOf(false) }
  Box {
    IconButton(onClick = { open = true }, modifier = Modifier.testTag("browsing-overflow")) {
      Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.overflow_menu_description), tint = contentColour)
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.testTag("browsing-overflow-menu")) {
      overflow.forEach { item ->
        DropdownMenuItem(
          text = { Text(item.title) },
          onClick = {
            open = false
            onItem(item)
          },
          modifier = Modifier.heightIn(min = 48.dp).testTag(menuTag(item)),
        )
      }
    }
  }
}

/**
 * The bottom bar of the reader and the web view: labelled actions in one row in the old order, on
 * [containerColour] with [contentColour] (the Custom Tab bottom bar's icons and labels), above the
 * navigation bar. Each action is at least 48 dp tall. A label takes up to two centred lines, and the
 * bar grows with them; when a single word of a label is wider than its action at a large text size,
 * every label shrinks together until the widest word fits, but never below the default text size.
 */
@Composable
fun BrowsingBottomBar(
  items: List<BrowsingMenuItem>,
  containerColour: Color,
  contentColour: Color,
  onItem: (BrowsingMenuItem) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (items.isEmpty()) return
  Surface(color = containerColour, contentColor = contentColour, modifier = modifier.fillMaxWidth().testTag("browsing-bottom-bar")) {
    BoxWithConstraints(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)) {
      val itemWidthPx = constraints.maxWidth / items.size
      val labelStyle = bottomBarLabelStyle(items, MaterialTheme.typography.labelSmall, itemWidthPx)
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        items.forEach { item ->
          Column(
            Modifier
              .weight(1f)
              .heightIn(min = 56.dp)
              .clickable(role = Role.Button, onClickLabel = item.title) { onItem(item) }
              .padding(vertical = 6.dp)
              .testTag(menuTag(item)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            MenuItemIcon(item, contentColour)
            Text(
              item.title,
              style = labelStyle,
              color = contentColour,
              textAlign = bottomBarLabelAlign(item.title, labelStyle, itemWidthPx),
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag(menuTag(item) + "-label"),
            )
          }
        }
      }
    }
  }
}

/**
 * A label that needs two lines centres both; a label on one line keeps the start alignment, which
 * draws it exactly as the one-line bar always did.
 */
@Composable
private fun bottomBarLabelAlign(title: String, style: TextStyle, itemWidthPx: Int): TextAlign {
  val measurer = rememberTextMeasurer()
  val density = LocalDensity.current
  return remember(title, style, itemWidthPx, density) {
    if (itemWidthPx <= 0) return@remember TextAlign.Unspecified
    val lines = measurer.measure(title, style, maxLines = 2, constraints = Constraints(maxWidth = itemWidthPx), density = density).lineCount
    if (lines > 1) TextAlign.Center else TextAlign.Unspecified
  }
}

/**
 * The label style of a bottom bar whose actions are [itemWidthPx] wide: [style] as it is, or, when
 * the widest single word of a label does not fit, [style] scaled down until it does, but never
 * below the default text size, so a word is not broken in the middle at a large text size.
 */
@Composable
private fun bottomBarLabelStyle(items: List<BrowsingMenuItem>, style: TextStyle, itemWidthPx: Int): TextStyle {
  val measurer = rememberTextMeasurer()
  val density = LocalDensity.current
  val titles = items.map { it.title }
  return remember(titles, style, itemWidthPx, density) {
    val room = itemWidthPx
    val widest = titles.flatMap { it.split(' ') }.filter { it.isNotEmpty() }.maxOfOrNull { word ->
      measurer.measure(word, style, softWrap = false, maxLines = 1, density = density).size.width
    } ?: 0
    if (widest <= room || room <= 0) return@remember style
    val fit = (room.toFloat() / widest).coerceAtLeast(1f / density.fontScale.coerceAtLeast(1f))
    style.copy(fontSize = style.fontSize * fit, lineHeight = style.lineHeight * fit, letterSpacing = style.letterSpacing * fit)
  }
}

/**
 * Bars that hide while the content scrolls down and return when it scrolls up (enter-always).
 * [offset] runs from 0 (shown) to -[limit] (hidden) in px; [fraction] is how far they are hidden.
 * While [canScroll] is false a scroll leaves the bars where they are, as the top bar's
 * enter-always behaviour does with its own `canScroll`.
 */
@Stable
class HideOnScrollState(initialOffset: Float = 0f, private val canScroll: () -> Boolean = { true }) {
  var limit by mutableFloatStateOf(0f)
  var offset by mutableFloatStateOf(initialOffset)
    private set

  val fraction: Float get() = if (limit <= 0f) 0f else (-offset / limit).coerceIn(0f, 1f)

  /** Bumped by each scroll, so a settle in progress stops as soon as a finger moves the bars. */
  private var scrollGeneration = 0
  private val settleMutex = MutatorMutex()

  /** Applies a scroll by [dy] px (positive when the content moves up, that is scrolling down). */
  fun onScroll(dy: Float) {
    scrollGeneration++
    offset = (offset - dy).coerceIn(-limit, 0f)
  }

  /** Snaps fully shown or fully hidden at rest. */
  fun settle() {
    offset = if (fraction > 0.5f) -limit else 0f
  }

  fun show() {
    offset = 0f
  }

  /** Slides fully shown or fully hidden from where the finger left the bars, as the top bar does. */
  suspend fun animateSettle() = animateTo(if (fraction > 0.5f) -limit else 0f)

  /** Slides the bars fully into view. */
  suspend fun animateShow() = animateTo(0f)

  /**
   * Springs the bars to [target]. A new settle cancels the one running, and a scroll that starts
   * meanwhile stops it at once, so the finger and the animation never fight over [offset].
   */
  private suspend fun animateTo(target: Float) {
    if (offset == target) return
    settleMutex.mutate {
      val started = scrollGeneration
      try {
        animate(offset, target, animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) { value, _ ->
          if (scrollGeneration != started) throw SettleInterrupted()
          offset = value
        }
      } catch (_: SettleInterrupted) {
        // The finger took over; the bars stay where the scroll puts them.
      }
    }
  }

  /** Ends a settle when a scroll starts; caught in [animateTo], never seen by callers. */
  private class SettleInterrupted : CancellationException("A scroll took over the bars")

  /** Reads list scroll deltas without consuming them, and settles the bars when the list comes to rest. */
  val connection: NestedScrollConnection = object : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
      if (!canScroll()) return Offset.Zero
      onScroll(-available.y)
      return Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
      animateSettle()
      return Velocity.Zero
    }
  }

}

/** Remembers bars that hide on scroll; they stay still while [canScroll] is false. */
@Composable
fun rememberHideOnScrollState(canScroll: () -> Boolean = { true }): HideOnScrollState {
  val current by rememberUpdatedState(canScroll)
  return remember { HideOnScrollState { current() } }
}

@Preview(name = "Web view bottom bar, 200% text", widthDp = 360, fontScale = 2f)
@Composable
private fun BrowsingBottomBarLargeFontPreview() {
  val context = LocalContext.current
  ChromerTheme {
    BrowsingBottomBar(
      items = browsingBottomBarItems(BrowsingScreen.WebView, bottomBar = true, text = context::getString),
      containerColour = MaterialTheme.colorScheme.surfaceContainer,
      contentColour = MaterialTheme.colorScheme.onSurfaceVariant,
      onItem = {},
    )
  }
}
