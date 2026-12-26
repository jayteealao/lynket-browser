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

package arun.com.chromer

import android.app.Application
import android.os.Build
import android.os.Looper
import androidx.core.app.NotificationManagerCompat
import arun.com.chromer.browsing.webview.IncognitoWebProfile
import arun.com.chromer.bubbles.system.BubbleReconciler
import arun.com.chromer.bubbles.system.BubbleStackWatcher
import arun.com.chromer.data.apps.store.AppDiskStore
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.util.debug.DebugHooks
import arun.com.chromer.util.image.ApplicationIconFetcher
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memoryCacheMaxSizePercentWhileInBackground
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber
import javax.inject.Inject

/**
 * Lynket Browser Application Class
 *
 * Phase 1.2: Migrated to Hilt (@HiltAndroidApp)
 * Settings and per-app rules live in DataStore; release 2.1.3's PaperDB rules are read once by
 * the per-app rule store's migration.
 */
@HiltAndroidApp
open class Lynket : Application(), SingletonImageLoader.Factory {

  // Injecting the two stores starts their hot copies on the IO scope without blocking.
  @Inject
  lateinit var userPreferencesRepository: UserPreferencesRepository

  @Inject
  lateinit var appDiskStore: AppDiskStore

  // Lazy: the class needs Android 10, and the app starts on older versions.
  @Inject
  lateinit var bubbleReconciler: Lazy<BubbleReconciler>

  @Inject
  lateinit var bubbleStackWatcher: Lazy<BubbleStackWatcher>

  // Lazy and at idle: the start loads no WebView unless an incognito profile was left behind.
  @Inject
  lateinit var incognitoWebProfile: Lazy<IncognitoWebProfile>

  override fun onCreate() {
    DebugHooks.from(this).installStrictModeIfRequested(this)
    super.onCreate()
    Timber.d(
      "Stores warming up: settings ready=%b, per-app rules ready=%b",
      userPreferencesRepository.snapshot.value != null,
      appDiskStore.snapshot.value != null,
    )

    if (BuildConfig.DEBUG) {
      // TODO: RxDogTag removed - no longer needed as RxJava is being phased out
      // RxDogTag.install()
      Timber.plant(Timber.DebugTree())
    }
    // Links now name their source app when they open, so the old app-detection service and its
    // notification channel are gone; remove the channel earlier versions created.
    NotificationManagerCompat.from(this).deleteNotificationChannel(OLD_APP_DETECTION_CHANNEL)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      bubbleReconciler.get().attach(this)
      bubbleStackWatcher.get().attach(this)
    }
    // Incognito web data that a killed session left goes before anything else uses the WebView.
    Looper.myQueue().addIdleHandler {
      incognitoWebProfile.get().cleanUpAtStart()
      false
    }
  }

  /**
   * The one image loader for Compose images, favicons and app icons. Network loading comes from
   * the OkHttp fetcher Coil registers on its own when coil-network-okhttp is on the classpath.
   * The memory cache shrinks to half while no Lynket screen is visible and returns to full size
   * when one starts.
   */
  override fun newImageLoader(context: PlatformContext): ImageLoader =
    ImageLoader.Builder(context)
      .components { add(ApplicationIconFetcher.Factory()) }
      .memoryCacheMaxSizePercentWhileInBackground(BACKGROUND_MEMORY_CACHE_PERCENT)
      .build()

  companion object {
    private const val OLD_APP_DETECTION_CHANNEL = "App detection service"

    /** Share of the memory cache kept while no Lynket screen is visible. */
    internal const val BACKGROUND_MEMORY_CACHE_PERCENT = 0.5
  }
}
