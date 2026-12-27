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

package arun.com.chromer

import android.app.Application
import android.os.Looper
import androidx.compose.ui.platform.AndroidUiDispatcher
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowMessageQueue

/** A run that is lost with the looper stops Compose's dispatcher, and [ComposeMainDispatcher] starts it again. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ComposeMainDispatcherTest {

  private val scope = CoroutineScope(AndroidUiDispatcher.Main)
  private val looper get() = shadowOf(Looper.getMainLooper())

  @Before
  fun startClean() = ComposeMainDispatcher.runWhatWasLost()

  @After
  fun leaveClean() {
    ComposeMainDispatcher.runWhatWasLost()
    scope.cancel()
    looper.idle()
  }

  @Test
  fun aRunLostWithTheLooperStopsTheDispatcherUntilItIsDone() {
    val ran = mutableListOf<String>()
    scope.launch { ran += "posted by the case before" }
    // What Robolectric does between two cases: the message is gone, the dispatcher's flag is not.
    Shadow.extract<ShadowMessageQueue>(Looper.getMainLooper().queue).reset()
    scope.launch { ran += "started by this case" }
    looper.idle()
    assertThat(ran).isEmpty()
    assertThat(ComposeMainDispatcher.believesARunIsPosted()).isTrue()

    ComposeMainDispatcher.runWhatWasLost()

    assertThat(ran).containsExactly("posted by the case before", "started by this case").inOrder()
    assertThat(ComposeMainDispatcher.believesARunIsPosted()).isFalse()
    scope.launch { ran += "after it" }
    looper.idle()
    assertThat(ran).contains("after it")
  }
}
