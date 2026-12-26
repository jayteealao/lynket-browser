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

package arun.com.chromer.browsing.customtabs.callbacks

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import arun.com.chromer.tabs.markIncognito
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A link copied from an incognito page is marked sensitive, so the keyboard and the clipboard preview hide it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CopyToClipboardReceiverTest {

  private val context: Application = ApplicationProvider.getApplicationContext()
  private val page = "https://example.com/secret"
  private val clipboard get() = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

  private fun copy(intent: Intent) = CopyToClipboardReceiver().onReceive(context, intent)

  private fun copyIntent() = Intent(context, CopyToClipboardReceiver::class.java).setData(Uri.parse(page))

  @Test
  fun anIncognitoCopyIsMarkedSensitive() {
    copy(copyIntent().markIncognito())

    val clip = clipboard.primaryClip!!
    assertThat(clip.getItemAt(0).text.toString()).isEqualTo(page)
    assertThat(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE")).isTrue()
  }

  @Test
  fun aNormalCopyIsNotMarkedSensitive() {
    copy(copyIntent())

    val clip = clipboard.primaryClip!!
    assertThat(clip.getItemAt(0).text.toString()).isEqualTo(page)
    assertThat(clip.description.extras?.containsKey("android.content.extra.IS_SENSITIVE") ?: false).isFalse()
  }
}
