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

package arun.com.chromer.debug

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent

/**
 * A speech recogniser for the device checks: a device or simulator under test cannot hear speech,
 * so this answers [RecognizerIntent.ACTION_RECOGNIZE_SPEECH] with a fixed text after 3 s, about the
 * time a person takes to say a few words, as a recogniser that covers the screen would. The text is
 * the `stub_text` extra, or `example.org`.
 *
 * Disabled in the manifest; a check turns on the opaque activity or [VoiceStubTranslucent] with
 * [VoiceStubSwitchReceiver] (Android 14 and later refuse `pm enable` from the shell), and off
 * again when it ends.
 */
open class VoiceStubActivity : Activity() {
  private val handler = Handler(Looper.getMainLooper())
  private val answer = Runnable {
    val text = intent.getStringExtra(STUB_TEXT) ?: DEFAULT_TEXT
    setResult(
      RESULT_OK,
      Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(text)),
    )
    finish()
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    handler.postDelayed(answer, ANSWER_DELAY_MS)
  }

  override fun onDestroy() {
    handler.removeCallbacks(answer)
    super.onDestroy()
  }

  private companion object {
    const val STUB_TEXT = "stub_text"
    const val DEFAULT_TEXT = "example.org"
    const val ANSWER_DELAY_MS = 3_000L
  }
}

/** The same recogniser in a see-through window, as a recogniser drawn as a dialog over the screen. */
class VoiceStubTranslucent : VoiceStubActivity()
