/*
 *
 *  Lynket
 *
 *  Copyright (C) 2022 Arunkumar
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package arun.com.chromer.browsing.backgroundloading

import android.app.Activity
import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import arun.com.chromer.browsing.customtabs.CustomTabActivity
import arun.com.chromer.browsing.webview.EmbeddableWebViewActivity
import arun.com.chromer.browsing.webview.WebViewActivity
import arun.com.chromer.shared.Constants.EXTRA_KEY_PRELOAD_TOKEN
import arun.com.chromer.shared.Privacy
import arun.com.chromer.util.ActivityLifeCycleCallbackAdapter
import timber.log.Timber
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

abstract class BrowsingBackgroundLoadingStrategy(
  private val application: Application,
) : BackgroundLoadingStrategy {

  abstract val activityClasses: List<Class<out Activity>>

  private val handler = Handler(Looper.getMainLooper())

  /** The waiting callback of each token, until its tab starts, the wait ends or it is cancelled. */
  private val waiting = ConcurrentHashMap<String, Application.ActivityLifecycleCallbacks>()

  /**
   * Waits for the tab that carries the returned token and moves it to the back 1 s after it starts.
   * Any other tab, of this page too, is left alone. The tab carries the privacy of its page.
   */
  override fun prepare(url: String, privacy: Privacy): String {
    val token = UUID.randomUUID().toString()
    val callback = object : ActivityLifeCycleCallbackAdapter() {
      override fun onActivityStarted(activity: Activity) {
        super.onActivityStarted(activity)
        try {
          val mine = activityClasses.any { it.isAssignableFrom(activity.javaClass) } &&
            activity.intent?.getStringExtra(EXTRA_KEY_PRELOAD_TOKEN) == token
          if (!mine) return
          cancel(token)
          handler.postDelayed({
            activity.moveTaskToBack(true)
            Timber.d("Moved the preloaded tab to the back")
          }, MOVE_DELAY_MS)
        } catch (e: Exception) {
          Timber.e(e)
          cancel(token)
        }
      }
    }
    waiting[token] = callback
    application.registerActivityLifecycleCallbacks(callback)
    // A tab that never starts (a refused start) leaves no callback behind.
    handler.postDelayed({ cancel(token) }, WAIT_LIMIT_MS)
    return token
  }

  override fun cancel(token: String) {
    waiting.remove(token)?.let(application::unregisterActivityLifecycleCallbacks)
  }

  /** Whether a callback still waits for the tab of [token]. */
  @VisibleForTesting
  internal fun isWaiting(token: String): Boolean = waiting.containsKey(token)

  companion object {
    const val MOVE_DELAY_MS = 1_000L
    const val WAIT_LIMIT_MS = 10_000L
  }
}

@Singleton
class WebViewBackgroundLoadingStrategy
@Inject
constructor(
  application: Application,
) : BrowsingBackgroundLoadingStrategy(application) {
  override val activityClasses: List<Class<out Activity>> = listOf(
    WebViewActivity::class.java,
    EmbeddableWebViewActivity::class.java
  )
}

@Singleton
class CustomTabBackgroundLoadingStrategy
@Inject
constructor(
  application: Application,
) : BrowsingBackgroundLoadingStrategy(application) {
  override val activityClasses: List<Class<out Activity>> = listOf(
    CustomTabActivity::class.java
  )
}
