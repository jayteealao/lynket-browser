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

package arun.com.chromer.browsing.article

import androidx.compose.ui.platform.UriHandler
import arun.com.chromer.util.WebUrl

/**
 * Where a link in the article text goes: a web link opens through Lynket ([openWebLink]), so it
 * keeps the reader's mode; any other link the reader allows (mail) goes to [fallback], the app
 * that handles it.
 */
class ReaderLinkHandler(
  private val fallback: UriHandler,
  private val openWebLink: (String) -> Unit,
) : UriHandler {
  override fun openUri(uri: String) {
    if (WebUrl.hasWebScheme(uri)) openWebLink(uri) else fallback.openUri(uri)
  }
}
