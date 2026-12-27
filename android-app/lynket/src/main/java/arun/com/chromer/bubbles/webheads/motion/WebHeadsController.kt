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

package arun.com.chromer.bubbles.webheads.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import arun.com.chromer.bubbles.webheads.motion.WebHeadMotion.ScreenBounds
import arun.com.chromer.bubbles.webheads.motion.WebHeadMotion.StackAnchor
import arun.com.chromer.data.website.model.Website
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/** What a web head shows. The composable reads it; the controller writes it. */
class WebHeadState(val url: String, val fromAmp: Boolean = false, val incognito: Boolean = false) {
  var website by mutableStateOf(Website().apply { url = this@WebHeadState.url })
  var favicon by mutableStateOf<ImageBitmap?>(null)

  /** Colour of the website, when one was found; else the theme colour is used. */
  var colour by mutableStateOf<Color?>(null)
  var isMaster by mutableStateOf(false)
  var badgeCount by mutableIntStateOf(1)

  /** Place in the stack that screen readers say, counted from the front: the newest head is 1 and the oldest is [badgeCount]. */
  var stackPosition by mutableIntStateOf(1)
  var badgeOnLeft by mutableStateOf(false)
  var lockedToTrash by mutableStateOf(false)
  var revealed by mutableStateOf(false)

  /**
   * True for a head the controller just added, until its window starts the entrance: the head then
   * grows in from nothing. A head built directly (a preview, a screenshot) draws at its size at once.
   */
  var entrancePending by mutableStateOf(false)
  var shrinking by mutableStateOf(false)
  var closing by mutableStateOf(false)
  var queued by mutableStateOf(false)

  private var shownPageState by mutableStateOf(PageState.Unknown)

  /**
   * Whether the head's page is ready; [HeadPageTracker] sets it from the open until the page
   * finishes. A move from loading to loaded or failed is a finish, and sets [announcingFinish].
   */
  var pageState: PageState
    get() = shownPageState
    internal set(value) {
      announcingFinish = shownPageState == PageState.Loading && (value == PageState.Loaded || value == PageState.Failed)
      shownPageState = value
    }

  /**
   * True from a finish of the head's page until the head has told screen readers once; running out
   * of time, a start or a new title is not a finish. The head clears it after it spoke.
   */
  var announcingFinish by mutableStateOf(false)
    internal set

  internal var destroyed = false
  internal var chainIndex = 0
  internal lateinit var x: Animatable<Float, AnimationVector1D>
  internal lateinit var y: Animatable<Float, AnimationVector1D>

  /** Current end value of a spring on each axis, or null while the axis decays or snaps. */
  internal var xTarget: Float? = null
  internal var yTarget: Float? = null

  val windowX: Int get() = x.value.toInt()
  val windowY: Int get() = y.value.toInt()
}

/** The trash target. */
class TrashState {
  /** 0 hidden, 0.9 shown, 1.0 grown under a dragged head. */
  var scale by mutableFloatStateOf(0f)
  var locked by mutableStateOf(false)
  var exiting by mutableStateOf(false)

  /** How many times a head has locked onto the trash: it grows by one on each lock, never while a head stays locked. */
  var lockCount by mutableIntStateOf(0)
    internal set
}

/** What the controller needs from the overlay: windows and the service actions. */
interface WebHeadHost {
  fun addHeadWindow(head: WebHeadState, x: Int, y: Int)
  fun moveHeadWindow(head: WebHeadState, x: Int, y: Int)
  fun setHeadWindowVisible(head: WebHeadState, visible: Boolean)
  fun removeHeadWindow(head: WebHeadState)
  fun onHeadClick(head: WebHeadState)
  fun onHeadsLongPress()
  fun onHeadDestroyed(head: WebHeadState, isLastHead: Boolean)

  /** The trash appeared under a drag or went away; screen readers see it only while it shows. */
  fun onTrashShown(shown: Boolean)

  /** [head] locked onto the trash or left it: the host plays the matching haptic tick on its window. */
  fun onTrashTick(head: WebHeadState, tick: TrashTick)
}

/** The moments of a drag over the trash that the person feels. */
enum class TrashTick {
  /** A head locked onto the trash. */
  LOCK,

  /** A head left the locked trash; lighter than [LOCK]. */
  LEAVE,
}

/**
 * Owns the web heads and moves them: drag, fling, edge snap, trash lock and close, the follower
 * chain, the queue beyond five heads and the coasting of the master. The rules follow the earlier
 * View web heads step for step. Every position change moves a window and recomposes nothing.
 *
 * [scope] runs on the main thread with a frame clock (the overlay uses AndroidUiDispatcher.Main).
 */
class WebHeadsController(
  private val host: WebHeadHost,
  private val scope: CoroutineScope,
  dispWidth: Int,
  dispHeight: Int,
  private val density: Float,
  screenWidthDp: Int,
  /** Width of a head window in px. */
  val headWindowPx: Int,
  /** Width of the trash window in px. */
  val trashWindowPx: Int,
  private val touchSlop: Float,
  private val minFlingVelocity: Float,
  private val spawnOnRight: Boolean,
  private val closeOnOpen: () -> Boolean,
) {
  /** Oldest first; the last one is the master. */
  private val heads = LinkedHashMap<String, WebHeadState>()
  val trash = TrashState()

  var dispWidth = dispWidth
    private set
  var dispHeight = dispHeight
    private set
  private var minHorizontalFlingVelocity = WebHeadMotion.minHorizontalFlingVelocity(screenWidthDp, density)
  var bounds: ScreenBounds = ScreenBounds.of(dispWidth, dispHeight, headWindowPx, density)
    private set

  /**
   * Where the stack rests, as a screen edge and a share of the height, so a new head spawns there
   * after a rotation, a fold or a resize. Null until the first head and after every head is gone.
   */
  var anchor: StackAnchor?
    get() {
      // The master's frames only note its position; the anchor is made from the last one when read.
      if (anchorFromFrame) {
        storedAnchor = StackAnchor.of(anchorFrameX, anchorFrameY, bounds, dispWidth)
        anchorFromFrame = false
      }
      return storedAnchor
    }
    private set(value) {
      storedAnchor = value
      anchorFromFrame = false
    }
  private var storedAnchor: StackAnchor? = null
  private var anchorFromFrame = false
  private var anchorFrameX = 0
  private var anchorFrameY = 0

  /**
   * True after a display change until a touch or a new head moves the master: its window still
   * has the pixels of the old display, so its frames must not move the anchor.
   */
  private var anchorHeld = false

  /**
   * Where the next head goes when the front head closes: the closing head's rest place, noted by
   * [destroy] as an edge and a share of the height, so the next head takes its place on a wall.
   */
  private var nextMasterAnchor: StackAnchor? = null

  private var chain: List<WebHeadState> = emptyList()
  private var displacementEnabled = true

  // Gesture state of the master.
  private var dragging = false

  /**
   * The finger on the master and a display change that waits for it, as one state. [holdFinger],
   * [holdResnapForFinger] and [releaseFinger] are its only transitions.
   */
  private enum class FingerHold {
    /** No finger on the master. */
    NONE,

    /** A finger holds the master. */
    HELD,

    /** A finger holds the master and the display changed under it: the heads move after the release. */
    HELD_RESNAP_AFTER,
  }

  private var fingerHold = FingerHold.NONE

  /** A finger went down on the master; [interruptedResnap] when it stopped a running re-snap. */
  private fun holdFinger(interruptedResnap: Boolean) {
    fingerHold = if (interruptedResnap || fingerHold == FingerHold.HELD_RESNAP_AFTER) FingerHold.HELD_RESNAP_AFTER else FingerHold.HELD
  }

  /** The display changed: true when a finger holds the master and the re-snap must wait for it. */
  private fun holdResnapForFinger(): Boolean {
    if (fingerHold == FingerHold.NONE) return false
    fingerHold = FingerHold.HELD_RESNAP_AFTER
    return true
  }

  /** The master the finger held stopped leading or closed, so its release will not reach this controller. */
  private fun forgetFinger() {
    releaseFinger()
    dragging = false
    caughtInFlight = false
    recentMoves.clear()
  }

  /** The finger is gone; returns whether a re-snap waited for it. */
  private fun releaseFinger(): Boolean {
    val resnapAfter = fingerHold == FingerHold.HELD_RESNAP_AFTER
    fingerHold = FingerHold.NONE
    return resnapAfter
  }
  private var userMovedHead = false

  /** The finger on the master stopped it while it moved, so a release settles it on a wall. */
  private var caughtInFlight = false
  private var initialDownX = 0
  private var initialDownY = 0
  private var downRawX = 0f
  private var downRawY = 0f
  private val recentMoves = ArrayDeque<Pair<Float, Float>>()
  private var coasting = false
  private var coastingJob: Job? = null

  /** The move of the heads after a display change, while it runs. */
  private var resnapJob: Job? = null

  val all: List<WebHeadState> get() = heads.values.toList()
  val master: WebHeadState? get() = heads.values.lastOrNull()
  val size: Int get() = heads.size
  val isEmpty: Boolean get() = heads.isEmpty()

  operator fun get(url: String): WebHeadState? = heads[url]

  operator fun contains(url: String): Boolean = heads.containsKey(url)

  /** Trash window position (top left) and centre. */
  val trashX: Int get() = dispWidth / 2 - trashWindowPx / 2
  val trashY: Int get() = dispHeight - dispHeight / 6 - trashWindowPx / 2
  private val trashCentreX: Int get() = trashX + trashWindowPx / 2
  private val trashCentreY: Int get() = trashY + trashWindowPx / 2
  private val trashLockX: Int get() = trashCentreX - headWindowPx / 2
  private val trashLockY: Int get() = trashCentreY - headWindowPx / 2

  /**
   * The display changed: a rotation, a fold, a resize, or another configuration change. When the
   * size changed, the open heads move to the stack's place in the new bounds.
   */
  fun updateDisplay(width: Int, height: Int, screenWidthDp: Int) {
    minHorizontalFlingVelocity = WebHeadMotion.minHorizontalFlingVelocity(screenWidthDp, density)
    // A theme, locale or font change keeps the size: the heads stay where they are.
    if (width == dispWidth && height == dispHeight) return
    // Read against the old display: a position noted by a frame belongs to the old bounds.
    val anchor = anchor
    dispWidth = width
    dispHeight = height
    bounds = ScreenBounds.of(width, height, headWindowPx, density)
    if (anchor == null) return
    this.anchor = anchor
    anchorHeld = true
    // A held head stays under the finger; the heads move when it lifts.
    if (!holdResnapForFinger()) resnap(anchor)
  }

  /**
   * Moves every open head to [target] in the current bounds: the front head to the stack's edge and
   * height with a spring that does not bounce, each follower behind it on its chain spring (the
   * front head's frames keep retargeting it, as in any move of the stack), and each queued head
   * (hidden) straight there. With animations off the spring ends at once. A touch, a new head or a
   * close stops it.
   */
  private fun resnap(target: StackAnchor) {
    cancelCoasting()
    resnapJob?.cancel()
    val visible = heads.values.filter { !it.destroyed && !it.queued }
    val leader = visible.lastOrNull() ?: return
    anchor = target
    anchorHeld = true
    val (mx, my) = target.position(bounds)
    val onRight = target.side == StackAnchor.Side.RIGHT
    heads.values.filter { !it.destroyed && it.queued }.forEach { snapTo(it, mx.toFloat(), my.toFloat()) }
    visible.dropLast(1).asReversed().forEachIndexed { i, follower ->
      val (x, y) = followerTarget(i, mx, my, onRight)
      springTo(follower, x.toFloat(), y.toFloat(), WebHeadMotion.followerSpring(follower.chainIndex))
    }
    leader.xTarget = mx.toFloat()
    leader.yTarget = my.toFloat()
    resnapJob = scope.launch {
      val moveX = launch { leader.x.animateTo(mx.toFloat(), WebHeadMotion.Resnap) { onFrame(leader) } }
      val moveY = launch { leader.y.animateTo(my.toFloat(), WebHeadMotion.Resnap) { onFrame(leader) } }
      joinAll(moveX, moveY)
      // A drag, a fling or a correction that took over an axis ends the re-snap without this.
      if (moveX.isCancelled || moveY.isCancelled || !leader.isMaster || leader.destroyed) return@launch
      // The front head has the new display's pixels again, so its frames may move the anchor.
      anchorHeld = false
      scheduleCoasting()
    }
  }

  private val resnapping: Boolean get() = resnapJob?.isActive == true

  /** Adds a head for [url] as the new master. */
  fun add(url: String, fromAmp: Boolean = false, incognito: Boolean = false): WebHeadState {
    resnapJob?.cancel()
    // A finger on the old master no longer holds the stack: its release goes to a follower.
    forgetFinger()
    heads.values.forEach { it.isMaster = false }
    val head = WebHeadState(url, fromAmp, incognito)
    val spawnX: Int
    val spawnY: Int
    val anchored = anchor?.position(bounds)
    if (anchored != null) {
      spawnX = anchored.first
      spawnY = anchored.second
    } else {
      spawnX = if (spawnOnRight) bounds.right else bounds.left
      spawnY = dispHeight / 3
    }
    anchor = StackAnchor.of(spawnX, spawnY, bounds, dispWidth)
    anchorHeld = false
    head.x = Animatable(spawnX.toFloat())
    head.y = Animatable(spawnY.toFloat())
    heads[url] = head
    head.isMaster = true
    coasting = false
    head.entrancePending = true
    host.addHeadWindow(head, spawnX, spawnY)
    head.revealed = true
    updateBadges()
    updateChain()
    onMasterMoved(head)
    scheduleCoasting()
    return head
  }

  /**
   * Replaces the head of [url] with a new one of the requested mode, at the stack's place as the
   * master. The old head and its window go at once, with no trash animation and no host callback:
   * nothing was closed by the person, and the service must not stop for it.
   */
  fun replace(url: String, fromAmp: Boolean, incognito: Boolean): WebHeadState {
    heads[url]?.let { old ->
      if (old.isMaster) {
        cancelCoasting()
        resnapJob?.cancel()
      }
      old.destroyed = true
      old.isMaster = false
      old.xTarget = null
      old.yTarget = null
      // A close on the trash that still runs must not move the new head's window.
      scope.launch(start = CoroutineStart.UNDISPATCHED) { old.x.stop() }
      scope.launch(start = CoroutineStart.UNDISPATCHED) { old.y.stop() }
      heads.remove(url)
      host.removeHeadWindow(old)
      // A head dragged when it was replaced leaves no trash behind.
      hideTrash()
    }
    return add(url, fromAmp, incognito)
  }

  // region Gestures of the master

  fun onTouchDown(head: WebHeadState, rawX: Float, rawY: Float) {
    if (!acceptsTouch(head)) return
    anchorHeld = false
    // The touch takes the head where it is; the stack finds its place again after the release.
    val interruptedResnap = resnapping
    if (interruptedResnap) resnapJob?.cancel()
    holdFinger(interruptedResnap)
    dragging = false
    recentMoves.clear()
    // A head in flight stops under the finger: its springs, fling or tuck-in end here, before its
    // place is read, so the drag starts where the head is.
    caughtInFlight = head.x.isRunning || head.y.isRunning
    head.xTarget = null
    head.yTarget = null
    // One launch per axis: a stop waits for the stopped animation, so one launch would stop y late.
    scope.launch(start = CoroutineStart.UNDISPATCHED) { head.x.stop() }
    scope.launch(start = CoroutineStart.UNDISPATCHED) { head.y.stop() }
    initialDownX = head.windowX
    initialDownY = head.windowY
    downRawX = rawX
    downRawY = rawY
    cancelCoasting()
  }

  fun onTouchMove(head: WebHeadState, rawX: Float, rawY: Float) {
    if (!acceptsTouch(head)) return
    recentMoves.addLast(rawX to rawY)
    while (recentMoves.size > 10) recentMoves.removeFirst()
    val offsetX = rawX - downRawX
    val offsetY = rawY - downRawY
    if (hypot(offsetX, offsetY) > touchSlop) dragging = true
    if (!dragging) return

    revealTrash()
    userMovedHead = true
    val x = (initialDownX + offsetX).toInt()
    val y = (initialDownY + offsetY).toInt()
    if (isNearTrash(head, x, y)) {
      trash.scale = 1f
      if (setTrashLocked(true)) host.onTrashTick(head, TrashTick.LOCK)
      springTo(head, trashLockX.toFloat(), trashLockY.toFloat(), WebHeadMotion.Snap)
    } else {
      if (setTrashLocked(false)) host.onTrashTick(head, TrashTick.LEAVE)
      if (trash.scale > 0f) trash.scale = 0.9f
      snapTo(head, x.toFloat(), y.toFloat())
    }
  }

  /**
   * Finger lifted. [velocityX] and [velocityY] are in px per second; [upRawX] and [upRawY] are the
   * raw screen position of the last event.
   */
  fun onTouchUp(head: WebHeadState, velocityX: Float, velocityY: Float, upRawX: Float, upRawY: Float) {
    if (!acceptsTouch(head)) return
    val resnapAfterRelease = releaseFinger()
    val dragged = dragging
    val caught = caughtInFlight
    caughtInFlight = false
    anchorHeld = false
    var flung = false
    // A head let go on the trash closes there: no fling carries it away first.
    if (!head.lockedToTrash && dragging && (abs(velocityX) > minFlingVelocity || abs(velocityY) > minFlingVelocity)) {
      val (fromX, fromY) = if (recentMoves.size >= 2) recentMoves[recentMoves.size - 2] else downRawX to downRawY
      val (toX, toY) = recentMoves.lastOrNull() ?: (upRawX to upRawY)
      val (vx, vy) = WebHeadMotion.adjustVelocities(fromX, fromY, toX, toY, velocityX, velocityY)
      val flingX = WebHeadMotion.interpolateXVelocity(vx, upRawX, dispWidth, minHorizontalFlingVelocity)
      flung = true
      dragging = false
      if (WebHeadMotion.flingReachesEdge(head.x.value, flingX, headWindowPx, dispWidth)) {
        decay(head, flingX, vy)
      } else {
        flingToEdge(head, flingX, vy)
      }
    }
    if (head.lockedToTrash) {
      // The trash plays its close but no longer takes touches: nothing is held over it now.
      stopTrashTouches()
      destroy(head, receiveCallback = true)
      return
    }
    dragging = false
    recentMoves.clear()
    if (resnapAfterRelease) {
      // The display changed during this touch. A fling ends at an edge of the new bounds by itself;
      // a drag leaves the stack on the edge where the head was let go; a tap returns it to its place.
      if (!flung) {
        val here = StackAnchor.of(head.windowX, head.windowY, bounds, dispWidth)
        resnap(if (dragged) here else anchor ?: here)
      }
    } else if (!flung && (userMovedHead || caught)) {
      stickToWall(head)
    }
    hideTrash()
    scheduleCoasting()
  }

  /**
   * The system took the touch over (a back swipe, a window that took the focus). The finger is
   * gone, but nothing was meant: no tap, no fling and no close on the trash. A dragged head goes to
   * its wall; a re-snap that waited for the finger runs.
   */
  fun onTouchCancel(head: WebHeadState) {
    if (!acceptsTouch(head)) return
    val resnapAfterRelease = releaseFinger()
    val dragged = dragging
    val caught = caughtInFlight
    caughtInFlight = false
    anchorHeld = false
    dragging = false
    recentMoves.clear()
    head.lockedToTrash = false
    displacementEnabled = true
    if (resnapAfterRelease) {
      val here = StackAnchor.of(head.windowX, head.windowY, bounds, dispWidth)
      resnap(if (dragged) here else anchor ?: here)
    } else if (userMovedHead || caught) {
      stickToWall(head)
    }
    hideTrash()
    scheduleCoasting()
  }

  fun onTap(head: WebHeadState) {
    if (!acceptsTouch(head)) return
    openHead(head)
  }

  fun onLongPress(head: WebHeadState) {
    if (!acceptsTouch(head)) return
    host.onHeadsLongPress()
  }

  /**
   * Opens the page of any shown head, front or not, as a screen reader, switch access or a
   * keyboard asks: no finger holds the stack, so the front-head rule of a touch does not apply. A
   * closed head or one hidden in the queue opens nothing.
   */
  fun openWithoutTouch(head: WebHeadState) {
    if (head.destroyed || head.queued) return
    openHead(head)
  }

  /** Shows the list of heads from any head that is not closed, as a screen reader asks. */
  fun showListWithoutTouch(head: WebHeadState) {
    if (head.destroyed) return
    host.onHeadsLongPress()
  }

  private fun openHead(head: WebHeadState) {
    if (closeOnOpen()) {
      head.shrinking = true
      scope.launch {
        delay(WebHeadMotion.CLOSE_ON_OPEN_MS)
        hideTrash()
        host.onHeadClick(head)
      }
    } else {
      hideTrash()
      host.onHeadClick(head)
    }
  }

  private fun acceptsTouch(head: WebHeadState) = !head.destroyed && head.isMaster && !head.queued

  // endregion

  // region Motion

  private fun snapTo(head: WebHeadState, x: Float, y: Float) {
    head.xTarget = null
    head.yTarget = null
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
      head.x.snapTo(x)
      head.y.snapTo(y)
      onFrame(head)
    }
  }

  private fun springTo(head: WebHeadState, x: Float?, y: Float?, spec: androidx.compose.animation.core.SpringSpec<Float>) {
    if (x != null && head.xTarget != x) {
      head.xTarget = x
      scope.launch { head.x.animateTo(x, spec) { onFrame(head) } }
    }
    if (y != null && head.yTarget != y) {
      head.yTarget = y
      scope.launch { head.y.animateTo(y, spec) { onFrame(head) } }
    }
  }

  private fun decay(head: WebHeadState, velocityX: Float, velocityY: Float) {
    head.xTarget = null
    head.yTarget = null
    scope.launch { head.x.animateDecay(velocityX, WebHeadMotion.FlingDecay) { onFrame(head) } }
    scope.launch { head.y.animateDecay(velocityY, WebHeadMotion.FlingDecay) { onFrame(head) } }
  }

  /**
   * Carries a fling that would slow to a stop before its edge, as on a wide window, to the edge it
   * points to: the release speed hands over to a spring that does not bounce, and the height
   * decays as in any fling.
   */
  private fun flingToEdge(head: WebHeadState, velocityX: Float, velocityY: Float) {
    val edge = (if (velocityX > 0) bounds.right else bounds.left).toFloat()
    // A bound correction to the same edge then leaves this spring running.
    head.xTarget = edge
    head.yTarget = null
    scope.launch { head.x.animateTo(edge, WebHeadMotion.FlingToEdge, initialVelocity = velocityX) { onFrame(head) } }
    scope.launch { head.y.animateDecay(velocityY, WebHeadMotion.FlingDecay) { onFrame(head) } }
  }

  private fun onFrame(head: WebHeadState) {
    if (head.destroyed) return
    val x = head.windowX
    val y = head.windowY
    host.moveHeadWindow(head, x, y)
    if (head.isMaster) {
      if (!anchorHeld) {
        anchorFrameX = x
        anchorFrameY = y
        anchorFromFrame = true
      }
      onMasterMoved(head)
      checkBounds(head)
      head.badgeOnLeft = x > dispWidth / 2
    }
  }

  /** Pulls a released master back inside the screen, as the earlier physics did. */
  private fun checkBounds(head: WebHeadState) {
    if (dragging || !head.isMaster || head.queued || coasting || resnapping) return
    val x = head.windowX
    val y = head.windowY
    val width = headWindowPx
    var targetX: Float? = null
    var targetY: Float? = null
    if (x + width >= dispWidth) targetX = bounds.right.toFloat()
    if (x - width <= 0) targetX = bounds.left.toFloat()
    if (y + width >= dispHeight) targetY = bounds.bottom.toFloat()
    if (y - width <= 0) targetY = bounds.top.toFloat()
    springTo(head, targetX, targetY, WebHeadMotion.Fling)
  }

  private fun stickToWall(head: WebHeadState) {
    val x = head.windowX
    val y = head.windowY
    val targetX = if (x > dispWidth / 2) bounds.right.toFloat() else bounds.left.toFloat()
    val targetY = when {
      y < bounds.top -> bounds.top.toFloat()
      y > bounds.bottom -> bounds.bottom.toFloat()
      else -> null
    }
    springTo(head, targetX, targetY, WebHeadMotion.Fling)
  }

  private fun onMasterMoved(master: WebHeadState) {
    val onRight = master.windowX > dispWidth / 2
    chain.asReversed().forEachIndexed { i, follower ->
      val (x, y) = followerTarget(i, master.windowX, master.windowY, onRight)
      springTo(follower, x.toFloat(), y.toFloat(), WebHeadMotion.followerSpring(follower.chainIndex))
    }
  }

  /** Where follower [i] (0 is right behind the master) rests behind a master at ([masterX], [masterY]). */
  private fun followerTarget(i: Int, masterX: Int, masterY: Int, onRight: Boolean): Pair<Int, Int> {
    val (dx, dy) = if (displacementEnabled) WebHeadMotion.chainOffset(i + 1, onRight, density) else 0 to 0
    return masterX + dx to masterY + dy
  }

  /** Followers and queue, as the earlier spring chain: oldest heads beyond five are hidden. */
  private fun updateChain() {
    chain.forEach { follower ->
      follower.xTarget = null
      follower.yTarget = null
      scope.launch { follower.x.stop(); follower.y.stop() }
    }
    val followers = ArrayList<WebHeadState>()
    val unqueued = ArrayList<WebHeadState>()
    var chainIndex = heads.size
    var index = heads.size
    for (head in heads.values) {
      if (!head.isMaster) {
        if (WebHeadMotion.isQueued(index)) {
          if (!head.queued) {
            head.queued = true
            host.setHeadWindowVisible(head, false)
          }
        } else {
          if (head.queued) {
            head.queued = false
            unqueued.add(head)
          }
          head.chainIndex = chainIndex
          followers.add(head)
        }
        chainIndex--
      } else if (head.queued) {
        head.queued = false
        host.setHeadWindowVisible(head, true)
      }
      index--
    }
    chain = followers
    displacementEnabled = true
    // A head that leaves the queue shows in its place behind the front head, not where it hid.
    val leader = heads.values.lastOrNull { it.isMaster }
    unqueued.forEach { head ->
      if (leader != null) {
        val i = followers.lastIndex - followers.indexOf(head)
        val (x, y) = followerTarget(i, leader.windowX, leader.windowY, leader.windowX > dispWidth / 2)
        snapTo(head, x.toFloat(), y.toFloat())
      }
      host.setHeadWindowVisible(head, true)
    }
  }

  private fun updateBadges() {
    val count = heads.size
    heads.values.reversed().forEachIndexed { index, head ->
      head.badgeCount = count
      head.stackPosition = index + 1
    }
  }

  private fun isNearTrash(head: WebHeadState, x: Int, y: Int): Boolean {
    val offset = headWindowPx / 2
    val distance = hypot((trashCentreX - (x + offset)).toFloat(), (trashCentreY - (y + offset)).toFloat())
    // Locking and letting go use two radii, so the lock does not flicker at the edge of the magnet.
    val radius = WebHeadMotion.MAGNETISM_DP * density * (if (head.lockedToTrash) WebHeadMotion.TRASH_RELEASE_FACTOR else 1f)
    val near = distance < radius
    head.lockedToTrash = near
    displacementEnabled = !near
    return near
  }

  private fun scheduleCoasting() {
    val master = master ?: return
    cancelCoasting()
    coastingJob = scope.launch {
      delay(WebHeadMotion.COASTING_DELAY_MS)
      coasting = true
      val quarter = headWindowPx / 4
      val target = if (master.windowX < dispWidth / 2) bounds.left - quarter else bounds.right + quarter
      springTo(master, target.toFloat(), null, WebHeadMotion.Fling)
    }
  }

  private fun cancelCoasting() {
    coasting = false
    coastingJob?.cancel()
    coastingJob = null
  }

  // endregion

  // region Trash

  /** Whether the host last heard that the trash shows. */
  private var trashShown = false

  private fun revealTrash() {
    trash.exiting = false
    if (trash.scale == 0f) trash.scale = 0.9f
    updateTrashShown()
  }

  fun hideTrash() {
    setTrashLocked(false)
    trash.scale = 0f
    updateTrashShown()
  }

  /**
   * Writes the lock only when it changes, so each lock counts once and a held head never repeats it.
   * Returns whether it changed.
   */
  private fun setTrashLocked(locked: Boolean): Boolean {
    if (trash.locked == locked) return false
    trash.locked = locked
    if (locked) trash.lockCount++
    return true
  }

  /** Tells the host the trash is done with touches while it still draws, as when a head closes on it. */
  private fun stopTrashTouches() {
    if (!trashShown) return
    trashShown = false
    host.onTrashShown(false)
  }

  /** Tells the host when the trash starts or stops showing, once per change. */
  private fun updateTrashShown() {
    val shown = trash.scale > 0f
    if (shown == trashShown) return
    trashShown = shown
    host.onTrashShown(shown)
  }

  // endregion

  // region Closing

  /** Closes the head for [url], as the context sheet and close-on-open do. */
  fun close(url: String) {
    heads[url]?.let { destroy(it, receiveCallback = true) }
  }

  /**
   * Closes [head]. On the trash it turns into a red X first; elsewhere it leaves at once. With
   * [receiveCallback] the host learns about it and the next head becomes the master.
   */
  fun destroy(head: WebHeadState, receiveCallback: Boolean) {
    if (head.destroyed) return
    if (head.isMaster) {
      // A head dragged or let go on the trash is not where the stack rests: the next head takes the
      // place where the drag began. Any other front head is at its place, or on its way there.
      val dragged = dragging || head.lockedToTrash
      val restX = if (dragged) initialDownX else head.windowX
      val restY = if (dragged) initialDownY else head.windowY
      nextMasterAnchor = StackAnchor.of(restX, restY, bounds, dispWidth)
      cancelCoasting()
      resnapJob?.cancel()
      // The held master is gone, so its release never comes.
      forgetFinger()
    }
    head.destroyed = true
    head.xTarget = null
    head.yTarget = null
    if (head.lockedToTrash) {
      closeOnTrash(head, receiveCallback)
      return
    }
    scope.launch { head.x.stop(); head.y.stop() }
    if (isAtTrash(head)) {
      head.closing = true
      scope.launch {
        delay(WebHeadMotion.TRASH_CLOSE_MS)
        finishDestroy(head, receiveCallback)
      }
    } else {
      finishDestroy(head, receiveCallback)
    }
  }

  /**
   * A head let go on the trash springs onto it and turns into a red X there, however far from the
   * lock point the finger left it. Its frames move its window here, since [onFrame] skips a closed
   * head; with animations off it lands at once.
   */
  private fun closeOnTrash(head: WebHeadState, receiveCallback: Boolean) {
    head.closing = true
    val lockX = trashLockX.toFloat()
    val lockY = trashLockY.toFloat()
    scope.launch {
      val moveToLock = listOf(
        launch { head.x.animateTo(lockX, WebHeadMotion.Snap) { moveClosingWindow(head) } },
        launch { head.y.animateTo(lockY, WebHeadMotion.Snap) { moveClosingWindow(head) } },
      )
      delay(WebHeadMotion.TRASH_CLOSE_MS)
      moveToLock.joinAll()
      finishDestroy(head, receiveCallback)
    }
  }

  /** Moves a closing head's window, while no new head has taken its address and window. */
  private fun moveClosingWindow(head: WebHeadState) {
    if (heads[head.url] === head) host.moveHeadWindow(head, head.windowX, head.windowY)
  }

  private fun isAtTrash(head: WebHeadState): Boolean {
    val distance = hypot((head.windowX - trashLockX).toFloat(), (head.windowY - trashLockY).toFloat())
    if (distance < 15 * density) {
      host.moveHeadWindow(head, trashLockX, trashLockY)
      return true
    }
    return false
  }

  private fun finishDestroy(head: WebHeadState, receiveCallback: Boolean) {
    // A head replaced while it closed is gone already, with its window: the head under its address
    // now is the new one, which stays.
    if (heads[head.url] !== head) return
    val wasMaster = head.isMaster
    head.isMaster = false
    heads.remove(head.url)
    host.removeHeadWindow(head)
    hideTrash()
    updateBadges()
    if (!receiveCallback) return
    val last = heads.isEmpty()
    host.onHeadDestroyed(head, last)
    if (!last) {
      if (wasMaster) {
        selectNextMaster()
      } else {
        // The followers behind the closed head move up to close the gap.
        updateChain()
        master?.let(::onMasterMoved)
      }
    }
  }

  private fun selectNextMaster() {
    val next = master ?: return
    next.isMaster = true
    next.lockedToTrash = false
    coasting = false
    updateChain()
    // The followers leave the trash, or the gap, for their places behind the new front head.
    onMasterMoved(next)
    // The noted place becomes a rest place on a wall of the current bounds, also when the head
    // closed in flight, tucked in, or the display changed while it closed.
    val (x, y) = (nextMasterAnchor ?: anchor ?: StackAnchor.of(next.windowX, next.windowY, bounds, dispWidth)).position(bounds)
    nextMasterAnchor = null
    springTo(next, x.toFloat(), y.toFloat(), WebHeadMotion.Fling)
  }

  /** Scales the trash out; [onEnd] runs when it is gone. */
  fun exitTrash(onEnd: () -> Unit) {
    trash.exiting = true
    trash.scale = 0f
    updateTrashShown()
    scope.launch {
      delay(WebHeadMotion.TRASH_EXIT_MS)
      onEnd()
    }
  }

  /** Removes every head without callbacks (service stop). */
  fun removeAll() {
    cancelCoasting()
    resnapJob?.cancel()
    heads.values.forEach { head ->
      head.destroyed = true
      host.removeHeadWindow(head)
    }
    heads.clear()
    chain = emptyList()
    releaseFinger()
    anchor = null
    anchorHeld = false
  }

  // endregion
}
