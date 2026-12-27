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

package arun.com.chromer.ui.intro

import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.getSystemService
import timber.log.Timber

/**
 * Asks Android to make Lynket the default browser: the browser role dialog on Android 10 and
 * later, the default apps settings screen before that. [onDone] runs after the person answers.
 *
 * When the person refused the role for good ("Don't ask again"), Android ends the role request at
 * once without showing anything; [onRefusedWithoutAsking], when given, runs then, before [onDone].
 */
@Composable
fun rememberDefaultBrowserRequest(onRefusedWithoutAsking: (() -> Unit)? = null, onDone: () -> Unit): () -> Unit {
  val context = LocalContext.current
  // When the last role request started; 0 when none is waiting for its answer.
  val roleAskedAt = remember { longArrayOf(0L) }
  val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    val askedAt = roleAskedAt[0]
    roleAskedAt[0] = 0L
    if (onRefusedWithoutAsking != null && askedAt != 0L && result.resultCode != Activity.RESULT_OK &&
      endedWithoutAsking(SystemClock.elapsedRealtime() - askedAt)
    ) {
      onRefusedWithoutAsking()
    }
    onDone()
  }
  return {
    val intent = defaultBrowserIntent(context)
    if (intent == null) {
      onDone()
    } else {
      try {
        roleAskedAt[0] = if (intent.action == Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS) 0L else SystemClock.elapsedRealtime()
        launcher.launch(intent)
      } catch (e: ActivityNotFoundException) {
        Timber.e(e, "No screen to choose the default browser")
        onDone()
      }
    }
  }
}

/**
 * Whether a refused role request came back too fast for a person to have seen the dialog. Android
 * gives no other sign of a refusal for good.
 */
// sdlc-debt: a time threshold stands in for "no dialog was shown"; a device that takes longer than
// it to end the request falls back to doing nothing, as before. Upgrade path: a platform signal.
internal fun endedWithoutAsking(elapsedMs: Long): Boolean = elapsedMs < ROLE_REFUSED_AT_ONCE_MS

internal const val ROLE_REFUSED_AT_ONCE_MS = 500L

/** The intent that asks for the browser role, or null when Lynket already holds it. */
internal fun defaultBrowserIntent(context: Context): Intent? {
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    val roles = context.getSystemService<RoleManager>()
    if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
      if (roles.isRoleHeld(RoleManager.ROLE_BROWSER)) return null
      return roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER)
    }
  }
  return Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
}
