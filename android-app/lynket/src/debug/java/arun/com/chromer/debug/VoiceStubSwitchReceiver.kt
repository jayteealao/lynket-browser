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

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import timber.log.Timber

/**
 * Turns the stub recognisers on and off for the voice device check:
 * `adb shell am broadcast -n arun.com.chromer.debug/arun.com.chromer.debug.VoiceStubSwitchReceiver
 * --es stub <opaque|translucent|off>`. The app may change its own components, which the shell may
 * not on Android 14 and later.
 */
class VoiceStubSwitchReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val on = when (intent.getStringExtra("stub")) {
      "opaque" -> VoiceStubActivity::class.java
      "translucent" -> VoiceStubTranslucent::class.java
      else -> null
    }
    for (stub in listOf(VoiceStubActivity::class.java, VoiceStubTranslucent::class.java)) {
      val state = if (stub == on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
      context.packageManager.setComponentEnabledSetting(ComponentName(context, stub), state, PackageManager.DONT_KILL_APP)
    }
    Timber.tag("VoiceStub").i("stub %s", on?.simpleName ?: "off")
  }
}
