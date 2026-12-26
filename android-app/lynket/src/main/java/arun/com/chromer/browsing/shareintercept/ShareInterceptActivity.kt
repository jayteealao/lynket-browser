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

// Phase 8: Converted from RxJava 2.x to Kotlin Coroutines
// - Replaced RxJava firstOrError() with Flow.first()
// - Replaced subscribeBy with lifecycleScope.launch
// - Use suspend functions instead of Observable chains

package arun.com.chromer.browsing.shareintercept

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Intent.*
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import arun.com.chromer.R
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.search.provider.SearchProviders
import arun.com.chromer.shared.Privacy
import arun.com.chromer.shared.base.activity.BaseActivity
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.util.SafeIntent
import arun.com.chromer.util.Utils
import arun.com.chromer.util.WebUrl
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@SuppressLint("GoogleAppIndexingApiWarning")
@AndroidEntryPoint
class ShareInterceptActivity : BaseActivity() {

  @Inject
  lateinit var tabsManager: TabsManager

  @Inject
  lateinit var searchProviders: SearchProviders

  @TargetApi(Build.VERSION_CODES.M)
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    // The window shows the action bar of its theme while text becomes a search; the platform bar
    // shows the activity's label only once the bar is asked for.
    actionBar?.title = title
    val safeIntent = SafeIntent(intent)
    try {
      val action = safeIntent.action
      var text: String? = null
      when (action) {
        ACTION_SEND -> if (safeIntent.hasExtra(EXTRA_TEXT)) {
          text = intent.extras?.getCharSequence(EXTRA_TEXT)?.toString()
        }
        ACTION_PROCESS_TEXT -> text = safeIntent.getStringExtra(EXTRA_PROCESS_TEXT)
      }
      if (text?.isNotEmpty() == true) {
        findAndOpenLink(text)
      } else {
        finish()
      }
    } catch (exception: Exception) {
      invalidLink()
    }
  }

  private fun findAndOpenLink(receivedText: String) {
    val urls = Utils.findURLs(receivedText)
    if (urls.isNotEmpty()) {
      // use only the first link
      val url = urls[0]
      openLink(url)
    } else {
      lifecycleScope.launch {
        try {
          val provider = searchProviders.selectedProvider.first()
          val searchUrl = provider.getSearchUrl(receivedText)
          openLink(searchUrl)
        } catch (e: Exception) {
          Timber.e(e)
          finish()
        }
      }
    }
  }

  /**
   * Hands the link on, then finishes; plain text is first turned into a search, which waits for the
   * engine. Only web links open: shared text such as a `file:`, `content:` or `intent:` address is
   * refused, and only its scheme is logged.
   */
  private fun openLink(url: String?) {
    when {
      url == null -> invalidLink()
      !WebUrl.hasWebScheme(url) -> {
        Timber.w("Refused a shared link with scheme %s", runCatching { url.toUri().scheme }.getOrNull())
        invalidLink()
      }
      else -> tabsManager.openUrl(this, website = Website(url), privacy = Privacy.Normal)
    }
    finish()
  }

  private fun invalidLink() {
    Toast.makeText(this, getString(R.string.invalid_link), Toast.LENGTH_SHORT).show()
    finish()
  }
}
