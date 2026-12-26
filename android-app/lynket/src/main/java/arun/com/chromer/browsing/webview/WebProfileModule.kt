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

package arun.com.chromer.browsing.webview

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The WebView profile calls; JVM tests replace them with a fake, as Robolectric has no WebView. */
@Module
@InstallIn(SingletonComponent::class)
abstract class WebProfileModule {
  @Binds
  abstract fun webProfileApi(api: AndroidxWebProfileApi): WebProfileApi
}
