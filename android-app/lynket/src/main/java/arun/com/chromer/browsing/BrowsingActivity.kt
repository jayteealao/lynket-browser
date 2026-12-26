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

import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import android.widget.Toast.LENGTH_SHORT
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import arun.com.chromer.R
import arun.com.chromer.bubbles.system.BubbleRefusedActivity
import arun.com.chromer.data.Result
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.settings.Preferences
import arun.com.chromer.shared.Constants.EXTRA_KEY_TOOLBAR_COLOR
import arun.com.chromer.shared.Constants.EXTRA_KEY_WEBSITE
import arun.com.chromer.shared.Privacy
import arun.com.chromer.shared.base.activity.BaseActivity
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.tabs.IncognitoTasks
import arun.com.chromer.tabs.isMarkedIncognito
import arun.com.chromer.util.Utils
import arun.com.chromer.util.events.EventBus
import arun.com.chromer.util.events.Event
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filter
import timber.log.Timber
import javax.inject.Inject

const val EXTRA_CURRENT_LOADING_URL = "EXTRA_CURRENT_LOADING_URL"

/** The saved mode of a page, so a rebuilt page keeps it whatever the setting says by then. */
private const val STATE_INCOGNITO = "arun.com.chromer.state.INCOGNITO"

/**
 * Class definition for activity that shows a webpage.
 */
@AndroidEntryPoint
abstract class BrowsingActivity : BaseActivity() {
  @Inject
  lateinit var eventBus: EventBus

  @Inject
  lateinit var preferences: Preferences

  @Inject
  lateinit var incognitoTasks: IncognitoTasks

  protected val browsingViewModel: BrowsingViewModel by viewModels()

  var website: Website? = null
  var incognito: Boolean = false

  /** The privacy of this page, for the links it opens and the reads it makes. */
  protected val privacy: Privacy
    get() = Privacy.of(incognito)

  protected var currentLoadingUrl: String? = null

  @SuppressLint("NewApi")
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (intent?.data == null) {
      Toast.makeText(this, getString(R.string.unsupported_link), LENGTH_SHORT).show()
      finish()
      return
    }
    if (!acceptsLink(intent.dataString!!)) {
      // Nothing loads for a refused link: no page details, no history, no page. The scheme is
      // logged, never the link.
      Timber.w("Refused a link with scheme %s", intent.data?.scheme)
      finish()
      return
    }
    // A page keeps the mode it opened in, also when it is rebuilt after the setting changed. A
    // request made without the mark opens incognito while full incognito is on.
    incognito = savedInstanceState?.takeIf { it.containsKey(STATE_INCOGNITO) }?.getBoolean(STATE_INCOGNITO)
      ?: (intent.isMarkedIncognito() || preferences.fullIncognitoMode())
    if (incognito && !intent.isMarkedIncognito()) {
      // Its task has no mark: the task search learns that it is incognito.
      incognitoTasks.add(taskId)
    }
    if (incognito) hideFromRecents()
    observeViewModel(savedInstanceState)
    setupMinimize()
  }

  /**
   * After the subclass opened its page in [onCreate]: when a bubble was refused for this link, the
   * message that says why opens above the page. Only on the first create, not after a recreation.
   */
  override fun onPostCreate(savedInstanceState: Bundle?) {
    super.onPostCreate(savedInstanceState)
    if (savedInstanceState == null && !isFinishing) {
      showRefusalMessage()
    }
  }

  /** Starts the refused-link message above this page; a subclass may wait until its page is on top. */
  protected open fun showRefusalMessage() {
    BubbleRefusedActivity.showIfRefused(this)
  }

  /**
   * Whether this screen reads the details of its page (title, icon, colour), which records a visit
   * in normal mode. A screen that only passes the link on to the tab that shows it reads none, so
   * one open records one visit: the tab's.
   */
  protected open val loadsPageDetails: Boolean = true

  /**
   * Recents shows no picture of an incognito page: from Android 13 its screenshot is off; before,
   * the window is secure, which also blocks screenshots and screen recording of the page.
   */
  private fun hideFromRecents() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      setRecentsScreenshotEnabled(false)
    } else {
      window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
  }

  /** Whether this screen may open [url]; checked in [onCreate] before anything loads. */
  protected open fun acceptsLink(url: String): Boolean = true

  open fun getCurrentUrl(): String = intent.dataString!!

  private fun setupMinimize() {
    // Phase 8: Migrated from RxJava to Kotlin Flow
    lifecycleScope.launch {
      eventBus.observe<Event.TabEvent.Minimized>()
        .filter(::minimizes)
        .collect {
          moveTaskToBack(true)
        }
    }
  }

  /**
   * Whether a minimize of [event] is for this page: its address, in its mode. With a normal and an
   * incognito tab of one page open, only the tab that asked goes to the back.
   */
  internal fun minimizes(event: Event.TabEvent.Minimized): Boolean =
    event.url.equals(getCurrentUrl(), ignoreCase = true) && event.incognito == incognito

  private fun observeViewModel(savedInstanceState: Bundle?) {
    if (!loadsPageDetails) return
    browsingViewModel.apply {
      // Collected from create to destroy, also while the activity is in the background.
      lifecycleScope.launch {
        website.collect { result ->
          if (result is Result.Success<*>) {
            this@BrowsingActivity.website = result.data as Website
            onWebsiteLoaded(this@BrowsingActivity.website!!)
          }
        }
      }
      lifecycleScope.launch {
        toolbarColor.collect { color -> onToolbarColorSet(color) }
      }
      lifecycleScope.launch {
        activityDescription.collect { task -> setTaskDescription(task) }
      }
    }

    when (savedInstanceState) {
      null -> {
        val websiteResult = Result.Success(
          IntentCompat.getParcelableExtra(intent, EXTRA_KEY_WEBSITE, Website::class.java)
              ?: Website(getCurrentUrl())
        )
        browsingViewModel.website.tryEmit(websiteResult)
        browsingViewModel.toolbarColor.tryEmit(intent.getIntExtra(
          EXTRA_KEY_TOOLBAR_COLOR,
          ContextCompat.getColor(this@BrowsingActivity, R.color.colorPrimary)
        ))
        loadWebsiteDetails(getCurrentUrl())
      }
      else -> {
        // Restore state
        val previousUrl = savedInstanceState.getString(EXTRA_CURRENT_LOADING_URL)
        if (previousUrl == null) {
          loadWebsiteDetails(getCurrentUrl())
        } else {
          loadWebsiteDetails(previousUrl)
        }
      }
    }
  }

  protected fun loadWebsiteDetails(url: String) {
    // The menu and Article mode act on the page on screen while its details load.
    if (website?.url != url) website = Website(url)
    browsingViewModel.loadWebSiteDetails(url, privacy)
    currentLoadingUrl = url
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    outState.putString(EXTRA_CURRENT_LOADING_URL, currentLoadingUrl)
    outState.putBoolean(STATE_INCOGNITO, incognito)
  }

  /**
   * Called when meta data about the current website is loaded.
   *
   */
  abstract fun onWebsiteLoaded(website: Website)

  protected open fun onToolbarColorSet(websiteThemeColor: Int) {
  }
}
