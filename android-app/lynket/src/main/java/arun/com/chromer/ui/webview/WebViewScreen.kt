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

package arun.com.chromer.ui.webview

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import arun.com.chromer.R
import arun.com.chromer.browsing.menu.BrowsingMenuItem
import arun.com.chromer.bubbles.BubblePageCount
import arun.com.chromer.ui.browsing.BrowsingBottomBar
import arun.com.chromer.ui.browsing.BrowsingTopBarActions
import arun.com.chromer.ui.browsing.HideOnScrollState
import arun.com.chromer.ui.theme.readableContentColor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** What the web view's bars show. [progress] is 0..100; at 100 the progress bar hides. */
data class WebViewPage(
  val title: String,
  val address: String,
  val progress: Int,
  /** Only a native bubble page has one. */
  val count: BubblePageCount? = null,
  /** Whether the page is loading, loaded, or failed to load and why. */
  val load: PageLoad = PageLoad.Loading,
)

/**
 * The web view's bars: the top bar collapses while the page scrolls down and returns when it
 * scrolls up (enter-always), and the bottom bar slides away with it, as the legacy toolbar and
 * bottom bar did. A WebView sends Compose no nested scroll, so the host feeds [onPageScroll] from
 * the WebView's scroll changes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
class WebViewBarsState {
  val top = TopAppBarState(initialHeightOffsetLimit = -Float.MAX_VALUE, initialHeightOffset = 0f, initialContentOffset = 0f)
  val bottom = HideOnScrollState()

  /** Counts page scroll changes, so the screen can settle the bottom bar once the page rests. */
  var scrollTick by mutableIntStateOf(0)
    private set

  /** The page's last scroll position in px. */
  private var lastY = 0

  /**
   * Brings the top bar to rest whole, shown or hidden, as the bottom bar does: the page under it is
   * resized only when the bar rests, so a bar left half-way would resize it at every pause. Near
   * the top of the page, where the page has scrolled less than the bar's height, it shows.
   */
  suspend fun settleTop() {
    val limit = top.heightOffsetLimit
    if (limit >= 0f || limit == -Float.MAX_VALUE) return
    val target = if (lastY < -limit || top.collapsedFraction <= 0.5f) 0f else limit
    if (top.heightOffset == target) return
    animate(top.heightOffset, target, animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) { value, _ ->
      top.heightOffset = value
    }
  }

  /** The page scrolled from [oldY] to [y] px. */
  fun onPageScroll(y: Int, oldY: Int) {
    scrollTick++
    lastY = y
    if (y <= 0) {
      top.heightOffset = 0f
      bottom.show()
      return
    }
    val dy = (y - oldY).toFloat()
    top.heightOffset -= dy
    bottom.onScroll(dy)
  }
}

/**
 * The web view: a top bar in the website colour with Close, the page title and address and the
 * browsing actions; a progress bar while the page loads; the page; and the bottom bar over the
 * page's end. [page] draws the WebView (the host wraps it in an AndroidView). A page that did not
 * load shows its cause and Retry ([onRetry]) in place of the page, under the same top bar, with no
 * progress bar and no bottom bar. A retry keeps the cause on screen with the progress bar until the
 * page loads or fails again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebViewScreen(
  page: WebViewPage,
  toolbarColour: Color,
  menuItems: List<BrowsingMenuItem>,
  bottomBarItems: List<BrowsingMenuItem>,
  bars: WebViewBarsState,
  onClose: () -> Unit,
  onMenuItem: (BrowsingMenuItem) -> Unit,
  onRetry: () -> Unit = {},
  modifier: Modifier = Modifier,
  notice: String? = null,
  onDismissNotice: () -> Unit = {},
  content: @Composable (Modifier) -> Unit,
) {
  val foreground = toolbarColour.readableContentColor()
  // A notice stays until the person dismisses it.
  val snackbars = remember { SnackbarHostState() }
  val dismissLabel = stringResource(R.string.web_view_notice_dismiss)
  val dismissed by rememberUpdatedState(onDismissNotice)
  LaunchedEffect(notice) {
    if (notice == null) {
      snackbars.currentSnackbarData?.dismiss()
      return@LaunchedEffect
    }
    val result = snackbars.showSnackbar(notice, actionLabel = dismissLabel, duration = SnackbarDuration.Indefinite)
    if (result == SnackbarResult.ActionPerformed) dismissed()
  }
  val behavior = TopAppBarDefaults.enterAlwaysScrollBehavior(state = bars.top, canScroll = { true })
  // A WebView reports no fling end, so the bars settle shown or hidden once scrolling stops.
  LaunchedEffect(bars) {
    snapshotFlow { bars.scrollTick }.collectLatest {
      delay(SCROLL_REST_MS)
      coroutineScope {
        launch { bars.bottom.animateSettle() }
        launch { bars.settleTop() }
      }
    }
  }
  val failure = page.load as? PageLoad.Failed
  // A bar that collapsed while the page scrolled shows again with the error, so Close is in reach.
  LaunchedEffect(failure != null) { if (failure != null) bars.top.heightOffset = 0f }
  Scaffold(
    modifier = modifier.fillMaxSize().testTag("webview-screen"),
    contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top).union(WindowInsets.ime),
    snackbarHost = {
      // The notice sits above the bottom bar and the navigation bar, and follows the bar as it slides away.
      val navigationBarBottom = WindowInsets.navigationBars.getBottom(LocalDensity.current)
      SnackbarHost(
        snackbars,
        Modifier
          .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val bottomBar = if (failure == null) (bars.bottom.limit + bars.bottom.offset).coerceAtLeast(0f) else 0f
            val lift = maxOf(navigationBarBottom.toFloat(), bottomBar).roundToInt()
            layout(placeable.width, placeable.height) { placeable.place(0, -lift) }
          }
          .testTag("webview-notice"),
      )
    },
    topBar = {
      Column {
        TopAppBar(
          title = {
            Column {
              Text(page.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("webview-title"))
              val showAddress = page.address.isNotEmpty() && page.address != page.title
              if (showAddress || page.count != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                  if (showAddress) {
                    Text(
                      page.address,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      style = MaterialTheme.typography.bodySmall,
                      modifier = Modifier.weight(1f, fill = false).testTag("webview-address"),
                    )
                  }
                  page.count?.let { BubbleCount(it, separated = showAddress) }
                }
              }
            }
          },
          navigationIcon = {
            IconButton(onClick = onClose, modifier = Modifier.testTag("webview-close")) {
              Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.close))
            }
          },
          actions = { BrowsingTopBarActions(menuItems, foreground, onMenuItem) },
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = toolbarColour,
            scrolledContainerColor = toolbarColour,
            titleContentColor = foreground,
            navigationIconContentColor = foreground,
            actionIconContentColor = foreground,
          ),
          scrollBehavior = behavior,
          modifier = Modifier.testTag("webview-top-bar"),
        )
        val retrying = failure?.retrying == true
        val progressModifier = Modifier.fillMaxWidth().testTag("webview-progress")
        if ((failure == null && page.progress in 0 until 100) || (retrying && page.progress in 1 until 100)) {
          LinearProgressIndicator(
            progress = { page.progress / 100f },
            color = foreground,
            trackColor = toolbarColour,
            modifier = progressModifier,
          )
        } else if (retrying) {
          // Before the first progress report, and at 100 until the load ends, a retry still shows.
          LinearProgressIndicator(color = foreground, trackColor = toolbarColour, modifier = progressModifier)
        }
      }
    },
  ) { padding ->
    // The top of the area under the bars when they last came to rest. The page is laid out to that
    // height and only moved while the top bar moves, so the WebView is not resized (and the page
    // not laid out again) on every scroll frame; once the bar rests, the page takes the room left.
    var restingTop by remember { mutableStateOf<Dp?>(null) }
    LaunchedEffect(padding) {
      var first = true
      snapshotFlow { padding.calculateTopPadding() }.collectLatest { top ->
        if (!first) delay(SCROLL_REST_MS)
        first = false
        restingTop = top
      }
    }
    Box(
      Modifier
        .fillMaxSize()
        .padding(start = padding.calculateStartPadding(LocalLayoutDirection.current), end = padding.calculateEndPadding(LocalLayoutDirection.current)),
    ) {
      val pageArea = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
      Box(
        Modifier
          .fillMaxSize()
          .layout { measurable, constraints ->
            val resting = restingTop ?: padding.calculateTopPadding()
            val top = resting.roundToPx()
            // While the bar collapses the page is only moved up, which would leave a strip at the
            // bottom. It is laid out as tall as it will be once the bar has gone, so it keeps that one
            // size until the bar rests, and the strip is covered.
            val collapsing = padding.calculateTopPadding() < resting
            val barHeight = if (collapsing) (-bars.top.heightOffsetLimit).coerceAtMost(top.toFloat()) else 0f
            val height = (constraints.maxHeight - top + barHeight.roundToInt()).coerceAtLeast(0)
            val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
            layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, top) }
          }
          // While the bar moves, the page is only drawn where the bar leaves it: the WebView keeps
          // its size and its place in the layout, which it would answer with a resize.
          .graphicsLayer { translationY = (padding.calculateTopPadding() - (restingTop ?: padding.calculateTopPadding())).toPx() },
      ) {
        if (failure != null) WebPageError(failure, onRetry, pageArea) else content(pageArea)
      }
      if (failure == null) {
        // Over the end of the screen, not of the moving page, so it never floats or dips while the
        // top bar moves.
        BrowsingBottomBar(
          bottomBarItems,
          containerColour = toolbarColour,
          contentColour = foreground,
          onItem = onMenuItem,
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .onSizeChanged { bars.bottom.limit = it.height.toFloat() }
            .graphicsLayer { translationY = -bars.bottom.offset },
        )
      }
    }
  }
}

/** The place of the page in the top bar. Figures keep their width, so a change does not jitter. */
@Composable
private fun BubbleCount(count: BubblePageCount, separated: Boolean) {
  val text = stringResource(R.string.bubble_page_count, count.position, count.total)
  val spoken = stringResource(R.string.bubble_page_count_spoken, count.position, count.total)
  val separator = stringResource(R.string.bubble_page_count_separator)
  Text(
    buildAnnotatedString {
      if (separated) withStyle(SpanStyle(fontWeight = FontWeight.Normal)) { append(separator) }
      append(text)
    },
    maxLines = 1,
    softWrap = false,
    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
    modifier = Modifier.testTag("webview-count").semantics { contentDescription = spoken },
  )
}

@Composable
fun rememberWebViewBarsState(): WebViewBarsState = remember { WebViewBarsState() }

/** How long the page must stop scrolling before the bottom bar settles. */
private const val SCROLL_REST_MS = 150L
