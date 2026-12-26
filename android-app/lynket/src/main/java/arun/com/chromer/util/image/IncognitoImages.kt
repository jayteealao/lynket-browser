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

package arun.com.chromer.util.image

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import arun.com.chromer.shared.Privacy
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest

/**
 * Images of an incognito page, head or article are kept in memory only: their requests neither read
 * nor write the image disk cache. A normal request keeps the loader's disk cache.
 */
fun ImageRequest.Builder.keepOnDiskUnless(privacy: Privacy): ImageRequest.Builder = apply {
  if (privacy.isIncognito) diskCachePolicy(CachePolicy.DISABLED)
}

/**
 * The model for an `AsyncImage` of [data]: [data] itself for a normal page, and a memory-only
 * request of it for an incognito one. Every image gives the privacy of its page, with no default.
 */
@Composable
fun rememberImageModel(data: Any?, privacy: Privacy): Any? {
  if (!privacy.isIncognito || data == null) return data
  val context = LocalPlatformContext.current
  return remember(data, context) { ImageRequest.Builder(context).data(data).keepOnDiskUnless(Privacy.Incognito).build() }
}
