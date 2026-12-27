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

package arun.com.chromer.browsing.backgroundloading

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import arun.com.chromer.shared.Constants.EXTRA_KEY_PRELOAD_TOKEN
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** A page that notes whether it was sent to the back. */
class PreloadedPage : Activity() {
  var movedToBack = false

  override fun moveTaskToBack(nonRoot: Boolean): Boolean {
    movedToBack = true
    return true
  }
}

/**
 * A background load moves to the back only the tab it started, which carries its token. A tab of
 * the same page that the person opens later stays in front, also when the preload's tab never
 * started.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BrowsingBackgroundLoadingStrategyTest {

  private val application: Application = RuntimeEnvironment.getApplication()

  private val strategy = object : BrowsingBackgroundLoadingStrategy(application) {
    override val activityClasses: List<Class<out Activity>> = listOf(PreloadedPage::class.java)
  }

  private val url = "https://example.com/page"

  private fun start(token: String?): PreloadedPage {
    val intent = Intent(application, PreloadedPage::class.java).setData(Uri.parse(url)).apply {
      token?.let { putExtra(EXTRA_KEY_PRELOAD_TOKEN, it) }
    }
    return Robolectric.buildActivity(PreloadedPage::class.java, intent).setup().get()
  }

  private fun after(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

  @Test
  fun theTabOfTheTokenGoesToTheBackAfterASecond() {
    val token = strategy.prepare(url, Privacy.Normal)

    val page = start(token)
    after(500)
    assertThat(page.movedToBack).isFalse()
    after(600)

    assertThat(page.movedToBack).isTrue()
    assertThat(strategy.isWaiting(token)).isFalse()
  }

  @Test
  fun aLaterTabOfTheSamePageWithoutTheTokenStaysInFront() {
    val token = strategy.prepare(url, Privacy.Normal)

    val opened = start(token = null)
    after(1_100)

    assertThat(opened.movedToBack).isFalse()
    assertThat(strategy.isWaiting(token)).isTrue()
  }

  @Test
  fun afterCancelNothingMoves() {
    val token = strategy.prepare(url, Privacy.Normal)
    strategy.cancel(token)

    val page = start(token)
    after(1_100)

    assertThat(page.movedToBack).isFalse()
    assertThat(strategy.isWaiting(token)).isFalse()
  }

  @Test
  fun aTabThatNeverStartsStopsTheWaitByItself() {
    val token = strategy.prepare(url, Privacy.Normal)

    after(BrowsingBackgroundLoadingStrategy.WAIT_LIMIT_MS + 100)
    val later = start(token = null)
    after(1_100)

    assertThat(strategy.isWaiting(token)).isFalse()
    assertThat(later.movedToBack).isFalse()
  }
}
