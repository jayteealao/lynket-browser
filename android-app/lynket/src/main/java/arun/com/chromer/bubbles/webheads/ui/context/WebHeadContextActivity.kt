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

package arun.com.chromer.bubbles.webheads.ui.context

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.Intent.EXTRA_TEXT
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import android.widget.Toast.LENGTH_SHORT
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.lifecycleScope
import arun.com.chromer.R
import arun.com.chromer.bubbles.webheads.WebHeadRow
import arun.com.chromer.bubbles.webheads.WebHeadRows
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.settings.Preferences
import arun.com.chromer.shared.Constants.TEXT_SHARE_INTENT
import arun.com.chromer.shared.Privacy
import arun.com.chromer.shared.base.activity.BaseActivity
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.ui.theme.ChromerThemeFromSettings
import arun.com.chromer.util.events.Event
import arun.com.chromer.util.events.EventBus
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Shows the open web heads in a bottom sheet over the current app. */
@AndroidEntryPoint
class WebHeadContextActivity : BaseActivity(), WebHeadContextActions {
  @Inject
  lateinit var tabsManager: TabsManager

  @Inject
  lateinit var eventBus: EventBus

  @Inject
  lateinit var webHeadRows: WebHeadRows

  /** The sites on the sheet: the open heads as the web head service publishes them. */
  internal val websites = mutableStateListOf<Website>()

  /** The open heads, for how each site opens (its mode and whether it is an AMP page). */
  private var rows: List<WebHeadRow> = emptyList()

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    setContent {
      ChromerThemeFromSettings {
        WebHeadContextSheet(websites = websites, actions = this)
      }
    }
    collectRows()
  }

  /**
   * Shows the open heads until the sheet is destroyed, also while it is behind another screen, and
   * closes the sheet when none is left. The list comes from the service, not from the launch
   * intent, so a sheet built again shows only the heads that are open. lifecycleScope starts on
   * Dispatchers.Main.immediate, so the current heads are on the sheet before onCreate returns.
   */
  private fun collectRows() {
    lifecycleScope.launch {
      webHeadRows.rows.collect { open ->
        rows = open
        websites.clear()
        websites.addAll(open.map { it.website })
        if (open.isEmpty()) finish()
      }
    }
  }

  override fun open(website: Website) {
    finish()
    // The head's own mode and AMP state: an incognito head opens incognito.
    val row = rows.firstOrNull { it.website.url == website.url }
    // Opened as a tap on the head opens it, from a context that is not an activity: the page gets a
    // task of its own and never joins the list's task, which the next opening of the list clears.
    tabsManager.openUrl(
      applicationContext,
      row?.website ?: website,
      fromApp = true,
      fromWebHeads = true,
      fromNewTab = false,
      fromAmp = row?.fromAmp ?: false,
      privacy = Privacy.of(row?.incognito ?: false),
    )
    if (Preferences.get(this).webHeadsCloseOnOpen()) {
      requestClose(website)
    }
  }

  /** Asks the web head service to close the head of [website]. */
  private fun requestClose(website: Website) {
    eventBus.tryEmit(Event.WebHeadEvent.CloseRequested(website.url))
  }

  override fun isIncognito(website: Website): Boolean = rows.firstOrNull { it.website.url == website.url }?.incognito ?: false

  override fun close(website: Website) {
    websites.removeAll { it.url == website.url }
    requestClose(website)
    if (websites.isEmpty()) finish()
  }

  override fun share(website: Website) {
    startActivity(
      Intent.createChooser(
        TEXT_SHARE_INTENT.putExtra(EXTRA_TEXT, website.url),
        getString(R.string.share),
      ),
    )
  }

  override fun copy(website: Website) {
    copyToClipboard(website.safeLabel(), website.preferredUrl())
  }

  override fun copyAll() {
    copyToClipboard("Websites", websites.joinToString(", ") { it.preferredUrl() })
  }

  override fun shareAll(format: ShareAllFormat) {
    val intent = when (format) {
      ShareAllFormat.CommaSeparated ->
        TEXT_SHARE_INTENT.putExtra(EXTRA_TEXT, websites.joinToString(", ") { it.preferredUrl() })
      ShareAllFormat.NewLineSeparated ->
        TEXT_SHARE_INTENT.putExtra(EXTRA_TEXT, websites.joinToString("\n") { it.preferredUrl() })
      ShareAllFormat.List -> Intent().apply {
        action = Intent.ACTION_SEND_MULTIPLE
        putParcelableArrayListExtra(
          Intent.EXTRA_STREAM,
          ArrayList(websites.mapNotNull { runCatching { Uri.parse(it.preferredUrl()) }.getOrNull() }),
        )
        type = "text/plain"
      }
    }
    startActivity(Intent.createChooser(intent, getString(R.string.share_all)))
  }

  override fun dismiss() {
    finish()
  }

  private fun copyToClipboard(label: String, url: String) {
    val clip = ClipData.newPlainText(label, url)
    val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(clip)
    Toast.makeText(this, getString(R.string.copied) + " " + url, LENGTH_SHORT).show()
  }
}
