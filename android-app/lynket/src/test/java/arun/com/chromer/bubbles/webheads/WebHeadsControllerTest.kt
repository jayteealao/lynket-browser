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

package arun.com.chromer.bubbles.webheads

import android.app.Application
import android.view.HapticFeedbackConstants
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.MotionDurationScale
import arun.com.chromer.bubbles.webheads.motion.TrashTick
import arun.com.chromer.bubbles.webheads.motion.WebHeadHost
import arun.com.chromer.bubbles.webheads.motion.WebHeadMotion
import arun.com.chromer.bubbles.webheads.motion.WebHeadMotion.StackAnchor
import arun.com.chromer.bubbles.webheads.motion.WebHeadMotion.StackAnchor.Side
import arun.com.chromer.bubbles.webheads.motion.WebHeadState
import arun.com.chromer.bubbles.webheads.motion.WebHeadsController
import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** A frame every 16 ms of virtual time. */
private class TestFrameClock : MonotonicFrameClock {
  private var frameNanos = 0L

  override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
    delay(16)
    frameNanos += 16_000_000L
    return onFrame(frameNanos)
  }
}

private class RecordingHost : WebHeadHost {
  val windows = LinkedHashMap<String, Pair<Int, Int>>()

  /** Every window move of each head, in order. */
  val moves = HashMap<String, MutableList<Pair<Int, Int>>>()

  /** Every window move with the head that asked for it, in order. */
  val movesByHead = ArrayList<Pair<WebHeadState, Pair<Int, Int>>>()
  val hidden = HashSet<String>()
  val clicked = ArrayList<String>()
  val destroyed = ArrayList<Pair<String, Boolean>>()
  var longPresses = 0

  /** Every time the trash showed (true) or went away (false), in order. */
  val trashShown = mutableListOf<Boolean>()

  override fun addHeadWindow(head: WebHeadState, x: Int, y: Int) {
    windows[head.url] = x to y
  }

  override fun moveHeadWindow(head: WebHeadState, x: Int, y: Int) {
    windows[head.url] = x to y
    moves.getOrPut(head.url) { ArrayList() }.add(x to y)
    movesByHead.add(head to (x to y))
  }

  override fun setHeadWindowVisible(head: WebHeadState, visible: Boolean) {
    if (visible) hidden.remove(head.url) else hidden.add(head.url)
  }

  /** Every head window removal, by url, in order. */
  val removed = ArrayList<String>()

  override fun removeHeadWindow(head: WebHeadState) {
    windows.remove(head.url)
    removed.add(head.url)
  }

  override fun onHeadClick(head: WebHeadState) {
    clicked.add(head.url)
  }

  override fun onHeadsLongPress() {
    longPresses++
  }

  override fun onHeadDestroyed(head: WebHeadState, isLastHead: Boolean) {
    destroyed.add(head.url to isLastHead)
  }

  override fun onTrashShown(shown: Boolean) {
    trashShown.add(shown)
  }

  /** Every haptic tick, as the head's url to the feedback constant, in order. */
  val haptics = mutableListOf<Pair<String, Int>>()

  override fun onTrashTick(head: WebHeadState, tick: TrashTick) {
    haptics.add(head.url to tick.feedbackConstant())
  }
}

/** Drag, fling, trash, chain, queue and coasting of the web heads, on virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WebHeadsControllerTest {
  private val width = 1080
  private val height = 2400
  private val density = 2.625f
  private val headPx = 178
  private val trashPx = 241
  private val host = RecordingHost()
  private var closeOnOpen = false

  /** [motionScale] is the system's animator duration scale; 0 is "Remove animations". */
  private fun TestScope.controller(motionScale: Float? = null) = WebHeadsController(
    host = host,
    scope = backgroundScope + TestFrameClock() +
      (motionScale?.let { scale -> object : MotionDurationScale { override val scaleFactor = scale } } ?: EmptyCoroutineContext),
    dispWidth = width,
    dispHeight = height,
    density = density,
    screenWidthDp = 411,
    headWindowPx = headPx,
    trashWindowPx = trashPx,
    touchSlop = 21f,
    minFlingVelocity = 131f,
    spawnOnRight = true,
    closeOnOpen = { closeOnOpen },
  )

  private fun TestScope.settle(ms: Long = 3_000) {
    advanceTimeBy(ms)
    runCurrent()
  }

  /** Drags [head] onto the trash and lets go there: it starts its close, which ends after TRASH_CLOSE_MS. */
  private fun TestScope.releaseOnTheTrash(c: WebHeadsController, head: WebHeadState) {
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(head)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    settle(1_000)
    c.onTouchUp(head, 0f, 0f, trashCentreX, trashCentreY)
    runCurrent()
  }

  @Test
  fun aLinkInTheOtherModeDuringTheCloseOfTheOnlyHeadKeepsItsNewHead() = runTest {
    val c = controller()
    val closing = c.add("https://a.example")
    settle()
    releaseOnTheTrash(c, closing)

    val replaced = c.replace("https://a.example", fromAmp = false, incognito = true)
    settle(WebHeadMotion.TRASH_CLOSE_MS + 50)

    assertThat(c["https://a.example"]).isSameInstanceAs(replaced)
    assertThat(c.size).isEqualTo(1)
    assertThat(host.windows).containsKey("https://a.example")
    assertThat(host.destroyed).isEmpty()
  }

  @Test
  fun aLinkInTheOtherModeDuringTheCloseOfAHeadBesideAnotherKeepsItsNewHead() = runTest {
    val c = controller()
    c.add("https://b.example")
    val closing = c.add("https://a.example")
    settle()
    releaseOnTheTrash(c, closing)

    val replaced = c.replace("https://a.example", fromAmp = false, incognito = true)
    settle(WebHeadMotion.TRASH_CLOSE_MS + 50)

    assertThat(c["https://a.example"]).isSameInstanceAs(replaced)
    assertThat(c.all.map { it.url }).containsExactly("https://b.example", "https://a.example").inOrder()
    assertThat(host.windows.keys).containsExactly("https://b.example", "https://a.example")
    assertThat(host.destroyed).isEmpty()
  }

  @Test
  fun aHeadReplacedWhileItIsDraggedTakesTheTrashAway() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    c.touchDownOn(head)
    c.onTouchMove(head, 700f, 900f)
    c.onTouchMove(head, 650f, 1000f)
    c.onTouchMove(head, 600f, 1100f)
    runCurrent()
    assertThat(host.trashShown).containsExactly(true)

    c.replace("https://a.example", fromAmp = false, incognito = true)
    runCurrent()

    assertThat(host.trashShown).containsExactly(true, false).inOrder()
    assertThat(c.trash.scale).isEqualTo(0f)
  }

  @Test
  fun aReplacedHeadIsOneNewHeadOfTheRequestedModeAtTheFrontWithNoCloseCallback() = runTest {
    val controller = controller()
    controller.add("https://a.example")
    val old = controller.add("https://b.example")
    controller.add("https://c.example")
    settle()

    val replaced = controller.replace("https://b.example", fromAmp = false, incognito = true)
    settle()

    assertThat(replaced).isNotSameInstanceAs(old)
    assertThat(replaced.incognito).isTrue()
    assertThat(controller["https://b.example"]).isSameInstanceAs(replaced)
    assertThat(controller.all.map { it.url }).containsExactly("https://a.example", "https://c.example", "https://b.example").inOrder()
    assertThat(controller.master).isSameInstanceAs(replaced)
    assertThat(replaced.isMaster).isTrue()
    assertThat(old.isMaster).isFalse()
    assertThat(host.removed).containsExactly("https://b.example")
    assertThat(host.windows).containsKey("https://b.example")
    assertThat(host.destroyed).isEmpty()
  }

  @Test
  fun first_head_spawns_on_the_right_edge_a_third_down() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    assertThat(host.windows["https://a.example"]).isEqualTo(c.bounds.right to height / 3)
    assertThat(head.isMaster).isTrue()
    assertThat(head.badgeCount).isEqualTo(1)
    assertThat(head.revealed).isTrue()
  }

  @Test
  fun newest_head_is_the_master_and_every_badge_counts_all() = runTest {
    val c = controller()
    val a = c.add("https://a.example")
    val b = c.add("https://b.example")
    val m = c.add("https://c.example")
    assertThat(a.isMaster).isFalse()
    assertThat(b.isMaster).isFalse()
    assertThat(m.isMaster).isTrue()
    assertThat(c.all.map { it.badgeCount }).containsExactly(3, 3, 3)
  }

  @Test
  fun heads_beyond_five_are_queued_and_hidden() = runTest {
    val c = controller()
    (1..7).forEach { c.add("https://$it.example") }
    assertThat(host.hidden).containsExactly("https://1.example", "https://2.example")
    assertThat(c["https://1.example"]!!.queued).isTrue()
    assertThat(c["https://3.example"]!!.queued).isFalse()
  }

  @Test
  fun followers_trail_the_master_by_the_chain_offset() = runTest {
    val c = controller()
    c.add("https://a.example")
    c.add("https://b.example")
    settle()
    val master = host.windows.getValue("https://b.example")
    val follower = host.windows.getValue("https://a.example")
    val (dx, dy) = WebHeadMotion.chainOffset(1, masterOnRight = master.first > width / 2, density = density)
    assertThat(follower).isEqualTo(master.first + dx to master.second + dy)
  }

  @Test
  fun dragging_moves_the_head_with_the_finger_and_shows_the_trash() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val (x0, y0) = host.windows.getValue(head.url)
    c.onTouchDown(head, 1000f, 800f)
    c.onTouchMove(head, 700f, 900f)
    runCurrent()
    assertThat(host.windows[head.url]).isEqualTo(x0 - 300 to y0 + 100)
    assertThat(c.trash.scale).isEqualTo(0.9f)
    assertThat(c.trash.locked).isFalse()
  }

  @Test
  fun a_move_inside_the_touch_slop_does_not_drag() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val start = host.windows.getValue(head.url)
    c.onTouchDown(head, 1000f, 800f)
    c.onTouchMove(head, 1010f, 805f)
    runCurrent()
    assertThat(host.windows[head.url]).isEqualTo(start)
    assertThat(c.trash.scale).isEqualTo(0f)
  }

  @Test
  fun a_release_mid_screen_snaps_to_the_nearer_edge() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    c.onTouchDown(head, 1000f, 800f)
    c.onTouchMove(head, 400f, 900f)
    runCurrent()
    c.onTouchUp(head, 0f, 0f, 400f, 900f)
    settle()
    assertThat(host.windows.getValue(head.url).first).isEqualTo(c.bounds.left)
    assertThat(c.trash.scale).isEqualTo(0f)
  }

  @Test
  fun a_fling_ends_at_an_edge() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    c.onTouchDown(head, 1000f, 800f)
    c.onTouchMove(head, 900f, 800f)
    c.onTouchMove(head, 800f, 800f)
    runCurrent()
    c.onTouchUp(head, -6000f, 0f, 800f, 800f)
    settle()
    val x = host.windows.getValue(head.url).first
    assertThat(x).isAnyOf(c.bounds.left, c.bounds.right)
  }

  @Test
  fun near_the_trash_the_head_locks_and_a_release_closes_it() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    val (x0, y0) = host.windows.getValue(head.url)
    c.onTouchDown(head, x0 + headPx / 2f, y0 + headPx / 2f)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    settle(1_000)
    assertThat(head.lockedToTrash).isTrue()
    assertThat(c.trash.locked).isTrue()
    assertThat(c.trash.scale).isEqualTo(1f)
    c.onTouchUp(head, 0f, 0f, trashCentreX, trashCentreY)
    runCurrent()
    assertThat(head.closing).isTrue()
    settle(WebHeadMotion.TRASH_CLOSE_MS + 50)
    assertThat(host.windows).doesNotContainKey(head.url)
    assertThat(host.destroyed).containsExactly(head.url to true)
  }

  @Test
  fun a_touch_the_system_takes_over_on_the_trash_closes_nothing() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    val (x0, y0) = host.windows.getValue(head.url)
    c.onTouchDown(head, x0 + headPx / 2f, y0 + headPx / 2f)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    settle(1_000)
    assertThat(head.lockedToTrash).isTrue()

    c.onTouchCancel(head)
    settle(1_000)

    assertThat(head.closing).isFalse()
    assertThat(host.destroyed).isEmpty()
    assertThat(host.windows).containsKey(head.url)
    assertThat(head.lockedToTrash).isFalse()
    assertThat(c.trash.scale).isEqualTo(0f)
    // Back on a wall, not left over the trash.
    val (x, _) = host.windows.getValue(head.url)
    assertThat(x <= c.bounds.left || x >= c.bounds.right).isTrue()
  }

  @Test
  fun a_short_touch_the_system_takes_over_opens_nothing() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val (x0, y0) = host.windows.getValue(head.url)
    c.onTouchDown(head, x0 + headPx / 2f, y0 + headPx / 2f)
    c.onTouchCancel(head)
    settle(1_000)
    assertThat(host.clicked).isEmpty()
    assertThat(host.destroyed).isEmpty()
  }

  @Test
  fun closing_the_master_makes_the_next_head_master() = runTest {
    val c = controller()
    val a = c.add("https://a.example")
    c.add("https://b.example")
    c.close("https://b.example")
    runCurrent()
    assertThat(a.isMaster).isTrue()
    assertThat(a.badgeCount).isEqualTo(1)
    assertThat(host.destroyed).containsExactly("https://b.example" to false)
  }

  @Test
  fun a_tap_opens_at_once_without_close_on_open() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    c.onTap(head)
    assertThat(host.clicked).containsExactly(head.url)
    assertThat(head.shrinking).isFalse()
  }

  @Test
  fun a_tap_with_close_on_open_shrinks_first() = runTest {
    closeOnOpen = true
    val c = controller()
    val head = c.add("https://a.example")
    c.onTap(head)
    assertThat(head.shrinking).isTrue()
    assertThat(host.clicked).isEmpty()
    settle(WebHeadMotion.CLOSE_ON_OPEN_MS + 1)
    assertThat(host.clicked).containsExactly(head.url)
  }

  @Test
  fun a_long_press_asks_for_the_list() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    c.onLongPress(head)
    assertThat(host.longPresses).isEqualTo(1)
  }

  @Test
  fun followers_ignore_touches() = runTest {
    val c = controller()
    val follower = c.add("https://a.example")
    c.add("https://b.example")
    c.onTap(follower)
    c.onLongPress(follower)
    assertThat(host.clicked).isEmpty()
    assertThat(host.longPresses).isEqualTo(0)
  }

  @Test
  fun an_idle_master_coasts_further_off_screen() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    settle(WebHeadMotion.COASTING_DELAY_MS + 3_000)
    assertThat(host.windows.getValue(head.url).first).isEqualTo(c.bounds.right + headPx / 4)
  }

  @Test
  fun remove_all_drops_every_window_without_callbacks() = runTest {
    val c = controller()
    c.add("https://a.example")
    c.add("https://b.example")
    c.removeAll()
    assertThat(host.windows).isEmpty()
    assertThat(host.destroyed).isEmpty()
    assertThat(c.isEmpty).isTrue()
  }

  /** The y a head rests at, at [ratio] of the height range the controller's bounds allow. */
  private fun WebHeadsController.yAt(ratio: Float): Int = bounds.top + (ratio * (bounds.bottom - bounds.top)).roundToInt()

  /** Drags [head] so its window sits at ([x], [y]) and releases it there, then lets it rest. */
  private fun TestScope.dragAndRelease(c: WebHeadsController, head: WebHeadState, x: Int, y: Int) {
    val (x0, y0) = host.windows.getValue(head.url)
    val downX = 1000f
    val downY = 800f
    val upX = downX + (x - x0)
    val upY = downY + (y - y0)
    c.onTouchDown(head, downX, downY)
    c.onTouchMove(head, upX, upY)
    runCurrent()
    c.onTouchUp(head, 0f, 0f, upX, upY)
    settle()
  }

  /** Leaves [head] resting on the left edge at [ratio] of the height range. */
  private fun TestScope.restOnLeftAt(c: WebHeadsController, head: WebHeadState, ratio: Float) {
    dragAndRelease(c, head, 100, c.yAt(ratio))
    assertThat(host.windows.getValue(head.url)).isEqualTo(c.bounds.left to c.yAt(ratio))
  }

  /** Turns the test phone to landscape. */
  private fun rotate(c: WebHeadsController) = c.updateDisplay(2400, 1080, 914)

  private fun assertNear(actual: Pair<Int, Int>?, expected: Pair<Int, Int>) {
    assertThat(actual).isNotNull()
    assertThat(actual!!.first).isEqualTo(expected.first)
    assertThat(abs(actual.second - expected.second)).isAtMost(1)
  }

  @Test
  fun a_new_head_after_a_rotation_spawns_on_the_stack_side_at_its_height_ratio() = runTest {
    val c = controller()
    val a = c.add("https://a.example")
    restOnLeftAt(c, a, 0.7f)
    rotate(c)
    c.add("https://b.example")
    val b = host.windows["https://b.example"]
    val expectedY = c.yAt(0.7f)
    assertNear(b, c.bounds.left to expectedY)
    assertThat(b!!.second).isIn(Range.closed(c.bounds.top, c.bounds.bottom))
    assertThat(b).isNotEqualTo(c.bounds.right to 1080 / 3)
  }

  @Test
  fun frames_after_a_rotation_do_not_move_the_stack() = runTest {
    val c = controller()
    val a = c.add("https://a.example")
    restOnLeftAt(c, a, 0.7f)
    rotate(c)
    settle(WebHeadMotion.COASTING_DELAY_MS + 3_000)
    c.add("https://b.example")
    assertNear(host.windows["https://b.example"], c.bounds.left to c.yAt(0.7f))
  }

  @Test
  fun a_stack_low_on_the_left_stays_inside_the_landscape_bounds() = runTest {
    val c = controller()
    val a = c.add("https://a.example")
    restOnLeftAt(c, a, 0.9f)
    rotate(c)
    c.add("https://b.example")
    val b = host.windows.getValue("https://b.example")
    assertThat(b.first).isEqualTo(c.bounds.left)
    assertThat(b.second).isIn(Range.closed(c.bounds.top, c.bounds.bottom))
  }

  @Test
  fun a_stack_on_the_right_keeps_its_side_after_a_rotation() = runTest {
    val c = controller()
    c.add("https://a.example")
    settle(1_000)
    val portraitRatio = (height / 3 - c.bounds.top).toFloat() / (c.bounds.bottom - c.bounds.top)
    rotate(c)
    c.add("https://b.example")
    assertNear(host.windows["https://b.example"], c.bounds.right to c.yAt(portraitRatio))
  }

  @Test
  fun a_rotation_there_and_back_keeps_the_stack() = runTest {
    val c = controller()
    val a = c.add("https://a.example")
    restOnLeftAt(c, a, 0.7f)
    rotate(c)
    c.updateDisplay(width, height, 411)
    c.add("https://b.example")
    assertNear(host.windows["https://b.example"], c.bounds.left to c.yAt(0.7f))
  }

  @Test
  fun remove_all_forgets_the_stack() = runTest {
    val c = controller()
    val a = c.add("https://a.example")
    restOnLeftAt(c, a, 0.7f)
    c.removeAll()
    c.add("https://b.example")
    assertThat(host.windows["https://b.example"]).isEqualTo(c.bounds.right to height / 3)
  }

  @Test
  fun a_touch_after_a_rotation_moves_the_stack_again() = runTest {
    val c = controller()
    val a = c.add("https://a.example")
    restOnLeftAt(c, a, 0.7f)
    rotate(c)
    dragAndRelease(c, a, 2100, c.yAt(0.3f))
    assertThat(host.windows.getValue(a.url)).isEqualTo(c.bounds.right to c.yAt(0.3f))
    c.add("https://b.example")
    assertNear(host.windows["https://b.example"], c.bounds.right to c.yAt(0.3f))
  }
  /** Leaves [head] resting on the right edge at [ratio] of the height range. */
  private fun TestScope.restOnRightAt(c: WebHeadsController, head: WebHeadState, ratio: Float) {
    dragAndRelease(c, head, 900, c.yAt(ratio))
    assertThat(host.windows.getValue(head.url)).isEqualTo(c.bounds.right to c.yAt(ratio))
  }

  private fun threeHeads(c: WebHeadsController): WebHeadState {
    c.add("https://a.example")
    c.add("https://b.example")
    return c.add("https://c.example")
  }

  /**
   * The master rests on the [side] edge at [ratio] of the height range of the current bounds, each
   * follower trails it by its chain offset, and every visible head is on that half of the screen
   * with its top inside the rest range (plus the chain offsets).
   */
  private fun assertStackAt(c: WebHeadsController, side: Side, ratio: Float) {
    val master = c.master!!
    val (mx, my) = StackAnchor(side, ratio).position(c.bounds)
    assertNear(host.windows[master.url], mx to my)
    val m = host.windows.getValue(master.url)
    val visible = c.all.filter { !it.queued }
    visible.dropLast(1).asReversed().forEachIndexed { i, follower ->
      val (dx, dy) = WebHeadMotion.chainOffset(i + 1, side == Side.RIGHT, density)
      assertThat(host.windows[follower.url]).isEqualTo(m.first + dx to m.second + dy)
    }
    visible.forEach { head ->
      val (x, y) = host.windows.getValue(head.url)
      val centre = x + headPx / 2
      if (side == Side.RIGHT) {
        assertThat(centre).isGreaterThan(c.dispWidth / 2)
      } else {
        assertThat(centre).isLessThan(c.dispWidth / 2)
      }
      assertThat(y).isIn(Range.closed(c.bounds.top, c.bounds.bottom + 5 * 4))
    }
  }

  @Test
  fun open_heads_move_to_the_stack_edge_after_a_rotation() = runTest {
    val c = controller()
    val master = threeHeads(c)
    restOnRightAt(c, master, 0.5f)
    val before = c.anchor!!
    rotate(c)
    settle()
    assertStackAt(c, Side.RIGHT, 0.5f)
    assertThat(c.anchor!!.side).isEqualTo(Side.RIGHT)
    assertThat(c.anchor!!.ratio).isWithin(0.001f).of(before.ratio)
  }

  @Test
  fun six_heads_low_on_the_left_stay_inside_after_a_rotation() = runTest {
    val c = controller()
    (1..6).forEach { c.add("https://$it.example") }
    val master = c.master!!
    restOnLeftAt(c, master, 0.9f)
    rotate(c)
    settle()
    assertStackAt(c, Side.LEFT, 0.9f)
    assertThat(c["https://1.example"]!!.queued).isTrue()
    assertThat(host.windows["https://1.example"]).isEqualTo(host.windows[master.url])
  }

  @Test
  fun the_resnap_does_not_bounce() = runTest {
    val c = controller()
    val master = threeHeads(c)
    restOnRightAt(c, master, 0.5f)
    val from = host.moves[master.url]?.size ?: 0
    rotate(c)
    val (tx, ty) = StackAnchor(Side.RIGHT, c.anchor!!.ratio).position(c.bounds)
    settle()
    val after = host.moves[master.url].orEmpty().drop(from)
    assertThat(after).isNotEmpty()
    after.zipWithNext().forEach { (a, b) ->
      assertThat(b.first).isAtLeast(a.first)
      assertThat(b.second).isAtMost(a.second)
    }
    after.forEach { (x, y) ->
      assertThat(x).isAtMost(tx)
      assertThat(y).isAtLeast(ty)
    }
    assertThat(after.last()).isEqualTo(tx to ty)
  }

  @Test
  fun a_head_under_the_finger_stays_there_during_a_rotation() = runTest {
    val c = controller()
    val master = threeHeads(c)
    c.onTouchDown(master, 1000f, 800f)
    val initial = host.windows.getValue(master.url)
    c.onTouchMove(master, 700f, 900f)
    runCurrent()
    val held = host.windows.getValue(master.url)
    rotate(c)
    settle(1_000)
    assertThat(host.windows[master.url]).isEqualTo(held)
    c.onTouchMove(master, 800f, 600f)
    assertThat(host.windows[master.url]).isEqualTo(initial.first - 200 to initial.second - 200)
    val release = StackAnchor.of(initial.first - 200, initial.second - 200, c.bounds, c.dispWidth)
    c.onTouchUp(master, 0f, 0f, 800f, 600f)
    settle()
    assertStackAt(c, release.side, release.ratio)
  }

  @Test
  fun a_tap_during_a_rotation_resnaps_after_the_release() = runTest {
    val c = controller()
    val master = threeHeads(c)
    restOnRightAt(c, master, 0.5f)
    val rest = host.windows.getValue(master.url)
    c.onTouchDown(master, 1000f, 800f)
    rotate(c)
    settle(1_000)
    assertThat(host.windows[master.url]).isEqualTo(rest)
    c.onTouchUp(master, 0f, 0f, 1000f, 800f)
    settle()
    assertStackAt(c, Side.RIGHT, 0.5f)
  }

  @Test
  fun a_new_head_under_a_held_finger_does_not_stall_the_next_rotation() = runTest {
    val c = controller()
    val held = threeHeads(c)
    c.onTouchDown(held, 1000f, 800f)
    // A link opens while the finger is down: the held head is a follower now, so its release is dropped.
    c.add("https://d.example")
    c.onTouchUp(held, 0f, 0f, 1000f, 800f)
    settle()
    val before = c.anchor!!
    rotate(c)
    settle()
    assertStackAt(c, before.side, before.ratio)
  }

  @Test
  fun closing_the_held_master_does_not_stall_the_next_rotation() = runTest {
    val c = controller()
    threeHeads(c)
    val held = c.master!!
    c.onTouchDown(held, 1000f, 800f)
    c.close(held.url)
    settle()
    val before = c.anchor!!
    rotate(c)
    settle()
    assertStackAt(c, before.side, before.ratio)
  }

  @Test
  fun a_drag_interrupts_the_resnap() = runTest {
    val c = controller()
    val master = threeHeads(c)
    restOnRightAt(c, master, 0.5f)
    rotate(c)
    advanceTimeBy(48)
    runCurrent()
    c.onTouchDown(master, 1000f, 800f)
    val atTouch = host.windows.getValue(master.url)
    c.onTouchMove(master, 700f, 900f)
    runCurrent()
    settle(1_000)
    assertThat(host.windows[master.url]).isEqualTo(atTouch.first - 300 to atTouch.second + 100)
  }

  @Test
  fun with_animations_off_heads_jump_after_a_rotation() = runTest {
    val c = controller(motionScale = 0f)
    val master = threeHeads(c)
    restOnRightAt(c, master, 0.5f)
    val (x0, y0) = host.windows.getValue(master.url)
    host.moves.clear()
    rotate(c)
    advanceTimeBy(16)
    runCurrent()
    assertStackAt(c, Side.RIGHT, 0.5f)
    val (tx, ty) = host.windows.getValue(master.url)
    // Each axis jumps from where it was to its end, with no position in between.
    host.moves.getValue(master.url).forEach { (x, y) ->
      assertThat(x).isAnyOf(x0, tx)
      assertThat(y).isAnyOf(y0, ty)
    }
  }

  @Test
  fun a_configuration_change_with_the_same_size_leaves_the_heads() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    settle(WebHeadMotion.COASTING_DELAY_MS + 3_000)
    val coasted = host.windows.getValue(head.url)
    assertThat(coasted.first).isEqualTo(c.bounds.right + headPx / 4)
    c.updateDisplay(width, height, 411)
    settle()
    assertThat(host.windows[head.url]).isEqualTo(coasted)
  }

  @Test
  fun a_resize_without_a_turn_resnaps_too() = runTest {
    val c = controller()
    val master = threeHeads(c)
    restOnRightAt(c, master, 0.5f)
    c.updateDisplay(1840, 2208, 701)
    settle()
    assertStackAt(c, Side.RIGHT, 0.5f)
  }

  /**
   * A controller on a window [widthDp] wide at density 2 (a 56 dp head in a 68 dp window), with
   * its own [wideHost], so one test can try several widths.
   */
  private fun TestScope.wideController(widthDp: Int, wideHost: RecordingHost) = WebHeadsController(
    host = wideHost,
    scope = backgroundScope + TestFrameClock(),
    dispWidth = widthDp * 2,
    dispHeight = 1600,
    density = 2f,
    screenWidthDp = widthDp,
    headWindowPx = 136,
    trashWindowPx = 184,
    touchSlop = 16f,
    minFlingVelocity = 100f,
    spawnOnRight = true,
    closeOnOpen = { false },
  )

  /**
   * Drags [head] from its window's centre to [releaseShare] of the window width in 100 px steps, the
   * last step pointing the way of the fling, then lets go at [dpPerSecond] towards the right or the
   * left; the release velocity is [dpPerSecond] times [density], in px per second.
   */
  private fun TestScope.flick(
    c: WebHeadsController,
    on: RecordingHost,
    head: WebHeadState,
    releaseShare: Float,
    towardsRight: Boolean,
    dpPerSecond: Float,
    density: Float = 2f,
    clearMovesBeforeRelease: Boolean = false,
  ) {
    val (x0, y0) = on.windows.getValue(head.url)
    val downX = x0 + c.headWindowPx / 2f
    val y = y0 + c.headWindowPx / 2f
    val releaseX = releaseShare * c.dispWidth
    val dir = if (towardsRight) 1f else -1f
    val approachX = releaseX - dir * 100f
    c.onTouchDown(head, downX, y)
    var x = downX
    val step = if (approachX > x) 100f else -100f
    while (abs(approachX - x) > 100f) {
      x += step
      c.onTouchMove(head, x, y)
    }
    c.onTouchMove(head, approachX, y)
    c.onTouchMove(head, releaseX, y)
    runCurrent()
    if (clearMovesBeforeRelease) on.moves.clear()
    c.onTouchUp(head, dir * dpPerSecond * density, 0f, releaseX, y)
  }

  @Test
  fun a_normal_flick_snaps_to_the_edge_it_points_to_on_every_width() = runTest {
    listOf(360, 768, 1_280).forEach { widthDp ->
      val toRight = RecordingHost()
      val r = wideController(widthDp, toRight)
      val a = r.add("https://a.example")
      flick(r, toRight, a, 0.45f, towardsRight = true, dpPerSecond = PHONE_FLICK_DP_S)
      settle()
      assertThat(toRight.windows.getValue(a.url).first).isEqualTo(r.bounds.right)

      val toLeft = RecordingHost()
      val l = wideController(widthDp, toLeft)
      val b = l.add("https://b.example")
      flick(l, toLeft, b, 0.55f, towardsRight = false, dpPerSecond = PHONE_FLICK_DP_S)
      settle()
      assertThat(toLeft.windows.getValue(b.url).first).isEqualTo(l.bounds.left)
    }
  }

  @Test
  fun a_gentle_flick_on_a_wide_window_still_reaches_its_edge() = runTest {
    val toRight = RecordingHost()
    val r = wideController(1_280, toRight)
    val a = r.add("https://a.example")
    flick(r, toRight, a, 0.45f, towardsRight = true, dpPerSecond = 300f)
    settle()
    assertThat(toRight.windows.getValue(a.url).first).isEqualTo(r.bounds.right)

    val toLeft = RecordingHost()
    val l = wideController(1_280, toLeft)
    val b = l.add("https://b.example")
    flick(l, toLeft, b, 0.55f, towardsRight = false, dpPerSecond = 300f)
    settle()
    assertThat(toLeft.windows.getValue(b.url).first).isEqualTo(l.bounds.left)
  }

  @Test
  fun a_wide_window_fling_does_not_bounce_past_the_edge() = runTest {
    val toRight = RecordingHost()
    val r = wideController(1_280, toRight)
    val a = r.add("https://a.example")
    flick(r, toRight, a, 0.5f, towardsRight = true, dpPerSecond = PHONE_FLICK_DP_S, clearMovesBeforeRelease = true)
    settle()
    val right = toRight.moves.getValue(a.url).map { it.first }
    assertThat(right).isNotEmpty()
    right.forEach { assertThat(it).isAtMost(r.bounds.right) }
    assertThat(right.last()).isEqualTo(r.bounds.right)

    val toLeft = RecordingHost()
    val l = wideController(1_280, toLeft)
    val b = l.add("https://b.example")
    flick(l, toLeft, b, 0.5f, towardsRight = false, dpPerSecond = PHONE_FLICK_DP_S, clearMovesBeforeRelease = true)
    settle()
    val left = toLeft.moves.getValue(b.url).map { it.first }
    assertThat(left).isNotEmpty()
    left.forEach { assertThat(it).isAtLeast(l.bounds.left) }
    assertThat(left.last()).isEqualTo(l.bounds.left)
  }

  @Test
  fun a_slow_release_on_a_wide_window_snaps_to_the_nearer_edge() = runTest {
    // Let go with no speed left of the middle, then just under the fling speed towards the right.
    listOf(0f, 40f).forEach { dpPerSecond ->
      val on = RecordingHost()
      val c = wideController(1_280, on)
      val head = c.add("https://a.example")
      flick(c, on, head, 0.45f, towardsRight = true, dpPerSecond = dpPerSecond)
      settle()
      assertThat(on.windows.getValue(head.url).first).isEqualTo(c.bounds.left)
    }
    val on = RecordingHost()
    val c = wideController(1_280, on)
    val head = c.add("https://a.example")
    flick(c, on, head, 0.55f, towardsRight = true, dpPerSecond = 0f)
    settle()
    assertThat(on.windows.getValue(head.url).first).isEqualTo(c.bounds.right)
  }

  @Test
  fun the_cap_follows_a_resize_to_a_wide_window() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    settle()
    // 1 280 dp at the phone's density of 2.625.
    c.updateDisplay(3360, 2100, 1_280)
    settle()
    flick(c, host, head, 0.5f, towardsRight = true, dpPerSecond = PHONE_FLICK_DP_S, density = density, clearMovesBeforeRelease = true)
    settle()
    val xs = host.moves.getValue(head.url).map { it.first }
    assertThat(xs).isNotEmpty()
    xs.forEach { assertThat(it).isAtMost(c.bounds.right) }
    assertThat(xs.last()).isEqualTo(c.bounds.right)
  }

  @Test
  fun every_head_knows_its_place_in_the_stack_front_first() = runTest {
    val c = controller()
    val a = c.add("https://a.example")
    val b = c.add("https://b.example")
    val m = c.add("https://m.example")
    assertThat(m.stackPosition).isEqualTo(1)
    assertThat(b.stackPosition).isEqualTo(2)
    assertThat(a.stackPosition).isEqualTo(3)
    assertThat(listOf(a, b, m).map { it.badgeCount }).containsExactly(3, 3, 3)
  }

  @Test
  fun closing_a_head_renumbers_the_stack() = runTest {
    val c = controller()
    val a = c.add("https://a.example")
    val b = c.add("https://b.example")
    val cc = c.add("https://c.example")
    c.add("https://d.example")
    c.close("https://d.example")
    runCurrent()
    assertThat(listOf(cc, b, a).map { it.stackPosition }).containsExactly(1, 2, 3).inOrder()
    assertThat(listOf(cc, b, a).map { it.badgeCount }).containsExactly(3, 3, 3)
    c.close("https://b.example")
    runCurrent()
    assertThat(listOf(cc, a).map { it.stackPosition }).containsExactly(1, 2).inOrder()
    assertThat(listOf(cc, a).map { it.badgeCount }).containsExactly(2, 2)
  }

  @Test
  fun a_lone_head_is_one_of_one() = runTest {
    val c = controller()
    val only = c.add("https://a.example")
    assertThat(only.stackPosition).isEqualTo(1)
    assertThat(only.badgeCount).isEqualTo(1)
    c.add("https://b.example")
    c.removeAll()
    val fresh = c.add("https://c.example")
    assertThat(fresh.stackPosition).isEqualTo(1)
    assertThat(fresh.badgeCount).isEqualTo(1)
  }

  /** Holds [head] down at its centre, as a finger does before a drag. */
  private fun WebHeadsController.touchDownOn(head: WebHeadState) {
    val (x0, y0) = host.windows.getValue(head.url)
    onTouchDown(head, x0 + headPx / 2f, y0 + headPx / 2f)
  }

  @Test
  fun the_trash_locks_once_while_a_head_stays_on_it() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(head)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    repeat(8) { i -> c.onTouchMove(head, trashCentreX + (i % 4) * 5f, trashCentreY - (i % 3) * 5f) }
    runCurrent()
    assertThat(c.trash.locked).isTrue()
    assertThat(c.trash.lockCount).isEqualTo(1)
  }

  @Test
  fun leaving_and_returning_locks_the_trash_again() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(head)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    runCurrent()
    assertThat(c.trash.lockCount).isEqualTo(1)
    c.onTouchMove(head, width / 2f, height / 2f)
    runCurrent()
    assertThat(c.trash.locked).isFalse()
    assertThat(c.trash.lockCount).isEqualTo(1)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    runCurrent()
    assertThat(c.trash.locked).isTrue()
    assertThat(c.trash.lockCount).isEqualTo(2)
    c.onTouchMove(head, width / 2f, height / 2f)
    c.onTouchUp(head, 0f, 0f, width / 2f, height / 2f)
    runCurrent()
    assertThat(c.trash.locked).isFalse()
    assertThat(c.trash.lockCount).isEqualTo(2)
  }

  @Test
  fun the_host_hears_when_the_trash_shows_and_hides() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    c.touchDownOn(head)
    c.onTouchMove(head, 700f, 900f)
    c.onTouchMove(head, 650f, 1000f)
    c.onTouchMove(head, 600f, 1100f)
    runCurrent()
    assertThat(host.trashShown).containsExactly(true)
    c.onTouchUp(head, 0f, 0f, 600f, 1100f)
    settle()
    assertThat(host.trashShown).containsExactly(true, false).inOrder()
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(head)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    settle(1_000)
    c.onTouchUp(head, 0f, 0f, trashCentreX, trashCentreY)
    settle(WebHeadMotion.TRASH_CLOSE_MS + 50)
    assertThat(host.destroyed).containsExactly(head.url to true)
    assertThat(host.trashShown).containsExactly(true, false, true, false).inOrder()
  }

  @Test
  fun a_release_on_the_trash_stops_its_touches_before_the_close_ends() = runTest {
    val c = controller()
    c.add("https://a.example")
    val head = c.add("https://b.example")
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(head)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    settle(1_000)
    c.onTouchUp(head, 0f, 0f, trashCentreX, trashCentreY)
    runCurrent()
    // The close still plays on the trash, but the trash window takes no touch meanwhile.
    assertThat(host.destroyed).isEmpty()
    assertThat(host.trashShown).containsExactly(true, false).inOrder()
    settle(WebHeadMotion.TRASH_CLOSE_MS + 50)
    assertThat(host.destroyed).containsExactly(head.url to false)
    assertThat(host.trashShown).containsExactly(true, false).inOrder()
  }

  @Test
  fun a_finger_resting_at_the_edge_of_the_magnet_does_not_flicker_the_lock() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    val magnet = WebHeadMotion.MAGNETISM_DP * density
    val edge = magnet * (1f + WebHeadMotion.TRASH_RELEASE_FACTOR) / 2f
    c.touchDownOn(head)
    // Just outside the magnet, before any lock: no lock.
    c.onTouchMove(head, trashCentreX, trashCentreY - edge)
    runCurrent()
    assertThat(c.trash.locked).isFalse()
    c.onTouchMove(head, trashCentreX, trashCentreY)
    runCurrent()
    assertThat(c.trash.locked).isTrue()
    // Back to the same spot and wobbling there: the head stays locked and nothing ticks again.
    repeat(6) { i -> c.onTouchMove(head, trashCentreX + (i % 2) * 6f, trashCentreY - edge + (i % 3) * 6f) }
    runCurrent()
    assertThat(c.trash.locked).isTrue()
    assertThat(host.haptics).hasSize(1)
    // Past the release radius it lets go, with one leave tick.
    c.onTouchMove(head, trashCentreX, trashCentreY - magnet * WebHeadMotion.TRASH_RELEASE_FACTOR - 10f)
    runCurrent()
    assertThat(c.trash.locked).isFalse()
    assertThat(host.haptics).hasSize(2)
  }

  @Test
  @Config(sdk = [34])
  fun locking_onto_the_trash_ticks_once_with_confirm() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(head)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    repeat(8) { i -> c.onTouchMove(head, trashCentreX + (i % 4) * 5f, trashCentreY - (i % 3) * 5f) }
    runCurrent()
    assertThat(host.haptics).containsExactly(head.url to HapticFeedbackConstants.CONFIRM)
  }

  @Test
  @Config(sdk = [29])
  fun before_android_11_the_lock_ticks_with_virtual_key() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(head)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    repeat(8) { i -> c.onTouchMove(head, trashCentreX + (i % 4) * 5f, trashCentreY - (i % 3) * 5f) }
    runCurrent()
    assertThat(host.haptics).containsExactly(head.url to HapticFeedbackConstants.VIRTUAL_KEY)
  }

  @Test
  @Config(sdk = [34])
  fun leaving_the_trash_ticks_once_with_clock_tick() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    val lock = head.url to HapticFeedbackConstants.CONFIRM
    val leave = head.url to HapticFeedbackConstants.CLOCK_TICK
    c.touchDownOn(head)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    runCurrent()
    c.onTouchMove(head, width / 2f, height / 2f)
    c.onTouchMove(head, width / 2f + 10f, height / 2f - 10f)
    c.onTouchMove(head, width / 2f - 10f, height / 2f + 10f)
    runCurrent()
    assertThat(host.haptics).containsExactly(lock, leave).inOrder()
    c.onTouchMove(head, trashCentreX, trashCentreY)
    runCurrent()
    assertThat(host.haptics).containsExactly(lock, leave, lock).inOrder()
    c.onTouchMove(head, width / 2f, height / 2f)
    c.onTouchUp(head, 0f, 0f, width / 2f, height / 2f)
    settle()
    assertThat(host.haptics).containsExactly(lock, leave, lock, leave).inOrder()
  }

  @Test
  fun closing_on_the_trash_gives_no_leave_tick() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(head)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    settle(1_000)
    c.onTouchUp(head, 0f, 0f, trashCentreX, trashCentreY)
    settle(WebHeadMotion.TRASH_CLOSE_MS + 50)
    assertThat(host.destroyed).containsExactly(head.url to true)
    assertThat(host.haptics).containsExactly(head.url to TrashTick.LOCK.feedbackConstant())
  }

  @Test
  fun a_drag_or_tap_away_from_the_trash_ticks_nothing() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    c.touchDownOn(head)
    c.onTouchMove(head, 700f, 900f)
    c.onTouchMove(head, 650f, 1000f)
    c.onTouchMove(head, 600f, 1100f)
    c.onTouchUp(head, 0f, 0f, 600f, 1100f)
    settle()
    c.touchDownOn(head)
    val (x0, y0) = host.windows.getValue(head.url)
    c.onTouchUp(head, 0f, 0f, x0 + headPx / 2f, y0 + headPx / 2f)
    c.onTap(head)
    settle()
    assertThat(host.haptics).isEmpty()
  }

  // region Closing, catching and the entry points without a touch

  /** Where a head rests on the trash: centred on the trash centre. */
  private fun WebHeadsController.trashLock(): Pair<Int, Int> =
    trashX + trashPx / 2 - headPx / 2 to trashY + trashPx / 2 - headPx / 2

  @Test
  fun the_front_head_closed_without_a_touch_hands_its_place_to_the_next() = runTest {
    val c = controller()
    val next = c.add("https://a.example")
    c.add("https://b.example")
    settle(1_000)

    c.close("https://b.example")
    settle(2_000)

    assertThat(next.isMaster).isTrue()
    assertNear(host.windows[next.url], c.bounds.right to height / 3)
  }

  @Test
  fun the_front_head_released_on_the_trash_hands_its_place_to_the_next() = runTest {
    val c = controller()
    val next = c.add("https://a.example")
    val front = c.add("https://b.example")
    settle(1_000)

    releaseOnTheTrash(c, front)
    settle(WebHeadMotion.TRASH_CLOSE_MS + 2_000)

    assertThat(host.destroyed).containsExactly(front.url to false)
    assertNear(host.windows[next.url], c.bounds.right to height / 3)
  }

  @Test
  fun the_front_head_closed_in_flight_hands_on_a_place_on_a_wall() = runTest {
    val c = controller()
    val next = c.add("https://a.example")
    val front = c.add("https://b.example")
    settle(1_000)
    c.touchDownOn(front)
    c.onTouchMove(front, 900f, 1_000f)
    c.onTouchMove(front, 700f, 1_100f)
    runCurrent()
    c.onTouchUp(front, -3_000f, 1_500f, 700f, 1_100f)
    settle(60)

    c.close(front.url)
    settle(2_000)

    val (x, y) = host.windows.getValue(next.url)
    assertThat(x).isAnyOf(c.bounds.left, c.bounds.right)
    assertThat(y).isIn(Range.closed(c.bounds.top, c.bounds.bottom))
  }

  @Test
  fun the_front_head_closed_while_tucked_in_hands_on_its_wall_inside_the_bounds() = runTest {
    val c = controller()
    val next = c.add("https://a.example")
    val front = c.add("https://b.example")
    settle(WebHeadMotion.COASTING_DELAY_MS + 2_000)
    assertThat(host.windows.getValue(front.url).first).isGreaterThan(c.bounds.right)

    c.close(front.url)
    settle(2_000)

    assertNear(host.windows[next.url], c.bounds.right to height / 3)
  }

  @Test
  fun a_follower_closed_in_the_middle_closes_the_gap_and_shows_the_waiting_head_beside_the_stack() = runTest {
    val c = controller()
    (1..6).forEach { c.add("https://$it.example") }
    val master = c.master!!
    assertThat(c["https://1.example"]!!.queued).isTrue()
    restOnLeftAt(c, master, 0.5f)

    c.close("https://4.example")
    runCurrent()

    // The waiting head shows on the stack's side, behind the front head, not where it waited.
    val waiting = c["https://1.example"]!!
    assertThat(waiting.queued).isFalse()
    assertThat(host.hidden).doesNotContain(waiting.url)
    assertThat(host.windows.getValue(waiting.url).first + headPx / 2).isLessThan(width / 2)
    settle(2_500)
    assertStackAt(c, Side.LEFT, 0.5f)
  }

  @Test
  fun a_touch_catches_a_head_in_flight_and_a_release_settles_it_on_a_wall() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    settle(1_000)
    c.touchDownOn(head)
    c.onTouchMove(head, 900f, 950f)
    c.onTouchMove(head, 800f, 1_000f)
    runCurrent()
    // A fling with a vertical part, caught 50 ms later.
    c.onTouchUp(head, -3_000f, 2_500f, 800f, 1_000f)
    settle(50)
    val (fx, fy) = host.windows.getValue(head.url)
    val catchX = fx + headPx / 2f
    val catchY = fy + headPx / 2f

    c.onTouchDown(head, catchX, catchY)
    runCurrent()
    val caught = host.windows.getValue(head.url)
    settle(300)

    // Both axes stay under the finger while it holds the head.
    assertThat(host.windows.getValue(head.url)).isEqualTo(caught)
    // A small drag moves it from there, with no jump.
    c.onTouchMove(head, catchX + 30f, catchY + 30f)
    runCurrent()
    assertThat(host.windows.getValue(head.url)).isEqualTo(caught.first + 30 to caught.second + 30)

    c.onTouchUp(head, 0f, 0f, catchX + 30f, catchY + 30f)
    settle()
    assertThat(host.windows.getValue(head.url).first).isAnyOf(c.bounds.left, c.bounds.right)
  }

  @Test
  fun a_head_caught_in_flight_and_let_go_without_a_drag_settles_on_a_wall() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    settle(1_000)
    c.touchDownOn(head)
    c.onTouchMove(head, 800f, 1_000f)
    runCurrent()
    c.onTouchUp(head, -3_000f, 0f, 800f, 1_000f)
    settle(50)
    val (fx, fy) = host.windows.getValue(head.url)

    c.onTouchDown(head, fx + headPx / 2f, fy + headPx / 2f)
    runCurrent()
    c.onTouchUp(head, 0f, 0f, fx + headPx / 2f, fy + headPx / 2f)
    settle()

    assertThat(host.windows.getValue(head.url).first).isAnyOf(c.bounds.left, c.bounds.right)
  }

  @Test
  fun a_quick_flick_into_the_magnet_closes_on_the_trash_with_its_animation() = runTest {
    val c = controller()
    val head = c.add("https://a.example")
    settle(1_000)
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(head)
    c.onTouchMove(head, trashCentreX, trashCentreY)
    runCurrent()
    assertThat(head.lockedToTrash).isTrue()
    val (x0, y0) = host.windows.getValue(head.url)
    val (lockX, lockY) = c.trashLock()
    // Let go at once, more than 15 dp from the lock point, with a flick's speed.
    assertThat(kotlin.math.hypot((x0 - lockX).toFloat(), (y0 - lockY).toFloat())).isGreaterThan(15 * density)
    c.onTouchUp(head, -2_000f, 4_000f, trashCentreX, trashCentreY)
    runCurrent()

    assertThat(head.closing).isTrue()
    settle(WebHeadMotion.TRASH_CLOSE_MS - 50)
    assertThat(host.windows).containsKey(head.url)
    assertThat(host.destroyed).isEmpty()
    val (x, y) = host.windows.getValue(head.url)
    assertThat(abs(x - lockX)).isAtMost(3)
    assertThat(abs(y - lockY)).isAtMost(3)

    settle(1_000)
    assertThat(host.windows).doesNotContainKey(head.url)
    assertThat(host.destroyed).containsExactly(head.url to true)
  }

  @Test
  fun after_a_flick_into_the_trash_the_followers_take_their_places_behind_the_next_head() = runTest {
    val c = controller()
    val front = threeHeads(c)
    settle(1_000)
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(front)
    c.onTouchMove(front, trashCentreX, trashCentreY)
    runCurrent()
    c.onTouchUp(front, 0f, 4_000f, trashCentreX, trashCentreY)
    settle(WebHeadMotion.TRASH_CLOSE_MS + 2_000)

    val next = c.master!!
    assertThat(next.url).isEqualTo("https://b.example")
    val m = host.windows.getValue(next.url)
    val (dx, dy) = WebHeadMotion.chainOffset(1, m.first > width / 2, density)
    assertThat(host.windows["https://a.example"]).isEqualTo(m.first + dx to m.second + dy)
  }

  @Test
  fun a_link_sent_while_its_head_closes_on_the_trash_moves_only_the_new_head() = runTest {
    val c = controller()
    val old = c.add("https://a.example")
    settle(1_000)
    val trashCentreX = c.trashX + trashPx / 2f
    val trashCentreY = c.trashY + trashPx / 2f
    c.touchDownOn(old)
    c.onTouchMove(old, trashCentreX, trashCentreY)
    runCurrent()
    c.onTouchUp(old, 0f, 0f, trashCentreX, trashCentreY)
    settle(32)

    val replaced = c.replace(old.url, fromAmp = false, incognito = true)
    val after = host.movesByHead.size
    settle(WebHeadMotion.TRASH_CLOSE_MS + 2_000)

    // The old head's close goes on, but never moves the window that its address now names.
    assertThat(host.movesByHead.drop(after).map { it.first }).doesNotContain(old)
    assertThat(c[old.url]).isSameInstanceAs(replaced)
    // The new head rests on a wall inside the bounds, not at the trash's lock point.
    val (x, y) = host.windows.getValue(old.url)
    assertThat(x).isAnyOf(c.bounds.left, c.bounds.right)
    assertThat(y).isIn(Range.closed(c.bounds.top, c.bounds.bottom))
    assertThat(x to y).isNotEqualTo(c.trashLock())
  }

  @Test
  fun a_screen_reader_opens_and_lists_from_any_shown_head() = runTest {
    val c = controller()
    val third = c.add("https://a.example")
    val second = c.add("https://b.example")
    c.add("https://c.example")

    c.openWithoutTouch(second)
    c.openWithoutTouch(third)
    c.showListWithoutTouch(second)
    c.showListWithoutTouch(third)

    assertThat(host.clicked).containsExactly(second.url, third.url).inOrder()
    assertThat(host.longPresses).isEqualTo(2)
    // A finger still works only on the front head.
    c.onTap(second)
    assertThat(host.clicked).hasSize(2)
  }

  @Test
  fun a_head_waiting_in_the_queue_or_closed_opens_nothing() = runTest {
    val c = controller()
    (1..7).forEach { c.add("https://$it.example") }
    val waiting = c["https://1.example"]!!
    assertThat(waiting.queued).isTrue()

    c.openWithoutTouch(waiting)
    val closed = c["https://5.example"]!!
    c.close(closed.url)
    c.openWithoutTouch(closed)
    c.showListWithoutTouch(closed)

    assertThat(host.clicked).isEmpty()
    assertThat(host.longPresses).isEqualTo(0)
  }

  @Test
  fun a_new_or_replaced_head_waits_for_its_entrance_and_a_built_one_does_not() = runTest {
    val c = controller()
    val added = c.add("https://a.example")
    val replaced = c.replace("https://a.example", fromAmp = false, incognito = true)

    assertThat(added.entrancePending).isTrue()
    assertThat(replaced.entrancePending).isTrue()
    assertThat(WebHeadState("https://b.example").entrancePending).isFalse()
  }

  // endregion

  private companion object {
    /** A normal flick of a thumb on a phone, in dp per second. */
    const val PHONE_FLICK_DP_S = 1_000f
  }
}
