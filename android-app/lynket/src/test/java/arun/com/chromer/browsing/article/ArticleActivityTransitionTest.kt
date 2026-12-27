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

package arun.com.chromer.browsing.article

import android.app.Activity
import android.content.Intent
import android.net.Uri
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.R
import arun.com.chromer.ui.reader.ReaderDismissDirection
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.URI
import java.nio.file.FileSystems

/**
 * The reader opens with a slide up from the bottom edge and closes with a slide down, and the
 * screen behind it does not move: on Android 14 and later through the activity's open and close
 * overrides, and before that through the pending transition of the start and of the finish.
 */
@HiltAndroidTest
class ArticleActivityTransitionTest : LynketRobolectricSuite() {

  @Before
  fun reset() {
    clearPreferences()
  }

  /**
   * Waits until Robolectric has closed the zip file system it opens on its fonts jar. A case at API 33
   * leaves it open for a few seconds after the case ends; when the API 36 sandbox loads its native
   * runtime in that time, it cannot open the same jar (FileSystemAlreadyExistsException), whatever
   * the reader does. Waiting here keeps every case independent of the order the cases run in.
   */
  @After
  fun awaitRobolectricFontsJarClosed() {
    val fonts = Thread.currentThread().contextClassLoader?.getResource("fonts/")?.toString() ?: return
    if (!fonts.startsWith("jar:")) return
    val jar = URI(fonts.substringBefore("!/"))
    val deadline = System.nanoTime() + 15_000_000_000L
    while (System.nanoTime() < deadline && runCatching { FileSystems.getFileSystem(jar) }.isSuccess) Thread.sleep(50)
  }

  private fun reader() = Robolectric.buildActivity(
    ArticleActivity::class.java,
    Intent(application, ArticleActivity::class.java).setData(Uri.parse("http://127.0.0.1/article.html")),
  )

  @Test
  fun onAndroid14AndLaterTheReaderSlidesUpOnOpenAndDownOnClose() {
    val activity = reader().setup().get()
    val shadow = shadowOf(activity)

    val open = shadow.getOverriddenActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN)!!
    assertThat(open.enterAnim).isEqualTo(R.anim.reader_slide_up)
    assertThat(open.exitAnim).isEqualTo(0)

    val close = shadow.getOverriddenActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE)!!
    assertThat(close.enterAnim).isEqualTo(0)
    assertThat(close.exitAnim).isEqualTo(R.anim.reader_slide_down)
  }

  @Test
  @Config(sdk = [33])
  fun beforeAndroid14TheStartAndTheFinishCarryTheSlide() {
    val controller = reader().create()
    val shadow = shadowOf(controller.get())
    assertThat(shadow.pendingTransitionEnterAnimationResourceId).isEqualTo(R.anim.reader_slide_up)
    assertThat(shadow.pendingTransitionExitAnimationResourceId).isEqualTo(0)

    controller.get().finish()

    assertThat(shadow.pendingTransitionEnterAnimationResourceId).isEqualTo(0)
    assertThat(shadow.pendingTransitionExitAnimationResourceId).isEqualTo(R.anim.reader_slide_down)
  }

  @Test
  fun onAndroid14AndLaterAPullUpPastTheEndLeavesUpward() {
    val activity = reader().setup().get()
    activity.closeByDrag(ReaderDismissDirection.Up)
    val close = shadowOf(activity).getOverriddenActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE)!!
    assertThat(close.enterAnim).isEqualTo(0)
    assertThat(close.exitAnim).isEqualTo(R.anim.reader_leave_up)
    assertThat(activity.isFinishing).isTrue()
  }

  @Test
  fun onAndroid14AndLaterAPullDownPastTheTopStillLeavesDownward() {
    val activity = reader().setup().get()
    activity.closeByDrag(ReaderDismissDirection.Down)
    val close = shadowOf(activity).getOverriddenActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE)!!
    assertThat(close.exitAnim).isEqualTo(R.anim.reader_slide_down)
    assertThat(activity.isFinishing).isTrue()
  }

  @Test
  @Config(sdk = [33])
  fun beforeAndroid14APullUpPastTheEndLeavesUpward() {
    val activity = reader().create().get()
    activity.closeByDrag(ReaderDismissDirection.Up)
    val shadow = shadowOf(activity)
    assertThat(shadow.pendingTransitionEnterAnimationResourceId).isEqualTo(0)
    assertThat(shadow.pendingTransitionExitAnimationResourceId).isEqualTo(R.anim.reader_leave_up)
  }

  @Test
  @Config(sdk = [33])
  fun beforeAndroid14APullDownPastTheTopStillLeavesDownward() {
    val activity = reader().create().get()
    activity.closeByDrag(ReaderDismissDirection.Down)
    assertThat(shadowOf(activity).pendingTransitionExitAnimationResourceId).isEqualTo(R.anim.reader_slide_down)
  }

  /** A reader that never rose with the slide (no address) leaves as the system does, whatever the pull. */
  @Test
  @Config(sdk = [33])
  fun aReaderOpenedWithoutTheSlideLeavesAsTheSystemDoes() {
    val activity = Robolectric.buildActivity(ArticleActivity::class.java, Intent(application, ArticleActivity::class.java)).create().get()
    val shadow = shadowOf(activity)
    val exitBefore = shadow.pendingTransitionExitAnimationResourceId
    activity.closeByDrag(ReaderDismissDirection.Up)
    assertThat(shadow.pendingTransitionExitAnimationResourceId).isEqualTo(exitBefore)
    assertThat(shadow.pendingTransitionExitAnimationResourceId).isNotEqualTo(R.anim.reader_leave_up)
  }

  @Test
  fun onAndroid14AndLaterAReaderOpenedWithoutTheSlideGetsNoUpwardExit() {
    val activity = Robolectric.buildActivity(ArticleActivity::class.java, Intent(application, ArticleActivity::class.java)).create().get()
    activity.closeByDrag(ReaderDismissDirection.Up)
    assertThat(shadowOf(activity).getOverriddenActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE)).isNull()
  }
}
