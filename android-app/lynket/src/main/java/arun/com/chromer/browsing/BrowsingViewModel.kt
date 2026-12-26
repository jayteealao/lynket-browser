// Phase 8: Converted from RxJava to Kotlin Coroutines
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

package arun.com.chromer.browsing

import android.annotation.TargetApi
import android.app.ActivityManager
import android.app.Application
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import arun.com.chromer.R
import arun.com.chromer.data.Result
import arun.com.chromer.data.website.WebsiteRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.settings.Preferences
import arun.com.chromer.shared.Constants
import arun.com.chromer.shared.Privacy
import arun.com.chromer.util.Utils
import arun.com.chromer.util.compat.TaskDescriptionCompat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * A simple view model delivering a Website from repo and handling related tasks.
 * Converted from RxJava to Kotlin Coroutines in Phase 8.
 * Uses @HiltViewModel for automatic Hilt injection.
 */
@TargetApi(Build.VERSION_CODES.LOLLIPOP)
@HiltViewModel
class BrowsingViewModel
@Inject
constructor(
  private val application: Application,
  private val preferences: Preferences,
  private val websiteRepository: WebsiteRepository
) : ViewModel() {

  /** A page to read, with the privacy of the page that asks. */
  private data class PageRequest(val url: String, val privacy: Privacy)

  /** A page read, with the request that read it, for the task description. */
  private data class PageRead(val website: Website, val request: PageRequest)

  private val websiteQueue = MutableSharedFlow<PageRequest>(extraBufferCapacity = Int.MAX_VALUE)
  private val taskDescriptionQueue = MutableSharedFlow<PageRead>(extraBufferCapacity = Int.MAX_VALUE)

  // Each stream keeps its latest value for a new collector and delivers every value, equal or
  // not, as the earlier LiveData fields did.
  val toolbarColor = MutableSharedFlow<Int>(replay = 1, extraBufferCapacity = Int.MAX_VALUE)
  val website = MutableSharedFlow<Result<Website>>(replay = 1, extraBufferCapacity = Int.MAX_VALUE)
  val activityDescription =
    MutableSharedFlow<ActivityManager.TaskDescription>(replay = 1, extraBufferCapacity = Int.MAX_VALUE)

  private val currentToolbarColor: Int get() = toolbarColor.replayCache.last()

  /** The page on screen now: the details of any earlier page are dropped when they arrive. */
  @Volatile
  private var latest: PageRequest? = null

  init {
    toolbarColor.tryEmit(ContextCompat.getColor(application, R.color.colorPrimary))

    // Monitor website requests
    viewModelScope.launch {
      websiteQueue
        .filter { it.url.isNotEmpty() }
        .flatMapMerge { request ->
          websiteFlow(request)
            .map { Result.Success(it) as Result<Website> }
            .catch { e -> emit(Result.Failure(e)) }
            .map { it to request }
            .flowOn(Dispatchers.IO)
        }
        .catch { e -> Timber.e(e) }
        .collect { (result, request) ->
          // Every lookup runs to its end, so each page's visit is recorded; only the page on
          // screen gets its details.
          if (request != latest) return@collect
          website.tryEmit(result)
          if (result is Result.Success) {
            taskDescriptionQueue.tryEmit(PageRead(result.data!!, request))
          }
        }
    }

    // Set task descriptions
    viewModelScope.launch {
      // An earlier page's description is dropped before and after its icon read, so it never
      // replaces the description of the page on screen.
      taskDescriptionQueue
        .filter { it.request == latest }
        .onEach { (website, request) ->
          val privacy = request.privacy
          // First update with basic info. An incognito page is only "Incognito mode" in Recents:
          // no title, no icon.
          val label = if (privacy.isIncognito) application.getString(R.string.incognito_mode) else website.safeLabel()
          setTaskDescription(TaskDescriptionCompat(label, null, currentToolbarColor))
        }
        .filter { !it.request.privacy.isIncognito }
        .map { (website, request) ->
          val privacy = request.privacy
          val iconColor = websiteRepository.getWebsiteIconWithPlaceholderAndColor(website, privacy)
          val selectedToolbarColor = when {
            !preferences.dynamiceToolbarEnabledAndWebEnabled() -> currentToolbarColor
            website.themeColor() != Constants.NO_COLOR -> website.themeColor()
            else -> iconColor.second
          }
          request to TaskDescriptionCompat(
            website.safeLabel(),
            iconColor.first,
            selectedToolbarColor
          )
        }
        .flowOn(Dispatchers.IO)
        .catch { e -> Timber.e(e) }
        .collect { (request, task) -> if (request == latest) setTaskDescription(task) }
    }
  }

  private fun setTaskDescription(task: TaskDescriptionCompat?) {
    task?.let {
      toolbarColor.tryEmit(task.color)
      if (Utils.ANDROID_LOLLIPOP) {
        activityDescription.tryEmit(task.toActivityTaskDescription())
      }
    }
  }

  private fun websiteFlow(request: PageRequest): Flow<Website> = if (request.privacy.isIncognito) {
    // An incognito page must leave no history row and no cache entry.
    websiteRepository.getWebsiteWithoutSaving(request.url)
  } else {
    websiteRepository.getWebsite(request.url, request.privacy)
  }

  /** Reads the details of [url]; an incognito page leaves no history row and no cache entry. */
  fun loadWebSiteDetails(url: String, privacy: Privacy) {
    val request = PageRequest(url, privacy)
    latest = request
    websiteQueue.tryEmit(request)
  }
}
