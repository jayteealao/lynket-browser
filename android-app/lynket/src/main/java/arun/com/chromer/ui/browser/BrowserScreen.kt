/*
 *  Lynket
 *
 *  Copyright (C) 2025 Arunkumar
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */

package arun.com.chromer.ui.browser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import timber.log.Timber

/**
 * The Browser key hands the address to [onOpen], which opens it by the person's settings (browsing
 * mode, Web View, article and AMP mode, an open tab of the page), then calls [onDone] to leave the
 * back stack. It draws nothing of its own.
 */
@Composable
fun BrowserScreen(
  url: String,
  onOpen: (String) -> Unit,
  onDone: () -> Unit,
) {
  LaunchedEffect(url) {
    try {
      onOpen(url)
    } catch (e: Exception) {
      // No address in the log.
      Timber.e(e, "Could not open a link")
    }
    onDone()
  }
  Box(Modifier.fillMaxSize())
}
