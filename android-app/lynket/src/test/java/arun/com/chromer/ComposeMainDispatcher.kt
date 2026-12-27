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

import androidx.compose.ui.platform.AndroidUiDispatcher
import kotlin.coroutines.ContinuationInterceptor

/**
 * Compose's one main-thread dispatcher, which every test case of a test JVM shares.
 *
 * It posts to the main looper only while its own flag says that nothing is posted yet. Robolectric
 * clears the looper between cases, so work that a case leaves posted, for example from a wait that
 * ends just as the case does, is lost while the flag stays set: from then on nothing runs on this
 * dispatcher, in any later case. On a phone the looper is never cleared, so this happens in tests only.
 */
object ComposeMainDispatcher {
  private val dispatcher by lazy { AndroidUiDispatcher.Main[ContinuationInterceptor] as AndroidUiDispatcher }

  private fun field(name: String) = AndroidUiDispatcher::class.java.getDeclaredField(name).apply { isAccessible = true }

  /** True when the dispatcher believes that a run is posted. */
  fun believesARunIsPosted(): Boolean =
    field("scheduledTrampolineDispatch").getBoolean(dispatcher) || field("scheduledFrameDispatch").getBoolean(dispatcher)

  /**
   * Does the run that was posted and lost, through the dispatcher's own callback: it runs what still
   * waits and clears the flag. Call it on the main thread before a case starts, when nothing of that
   * case is posted yet.
   */
  fun runWhatWasLost() {
    if (believesARunIsPosted()) (field("dispatchCallback").get(dispatcher) as Runnable).run()
  }
}
