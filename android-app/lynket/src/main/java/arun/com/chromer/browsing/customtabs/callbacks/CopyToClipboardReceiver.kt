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

package arun.com.chromer.browsing.customtabs.callbacks

import android.content.BroadcastReceiver
import arun.com.chromer.browsing.customtabs.browsingUrl
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.widget.Toast
import arun.com.chromer.R
import arun.com.chromer.tabs.isMarkedIncognito

/**
 * Copies the page address to the clipboard, from the Custom Tab menu and from Lynket's own menus.
 * The copy of an incognito page (a marked intent) is marked sensitive, so from Android 13 the
 * clipboard preview and the keyboard do not show it.
 */
class CopyToClipboardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val urlToCopy = intent.browsingUrl()
        if (urlToCopy != null) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText(context.packageName, urlToCopy)
            if (intent.isMarkedIncognito()) {
                clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
            }
            clipboard.setPrimaryClip(clip)
            showToast(context, context.getString(R.string.copied) + " " + urlToCopy)
        } else {
            showToast(context, context.getString(R.string.unxp_err))
        }
    }

    private fun showToast(context: Context, msgToShow: String) {
        Toast.makeText(context, msgToShow, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        /** `ClipDescription.EXTRA_IS_SENSITIVE`, which the platform honours from Android 13. */
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}
