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
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn

/** Every Hilt test gets [FakeWebProfileApi], with profiles unsupported as Robolectric reports them. */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [WebProfileModule::class])
abstract class TestWebProfileModule {
  @Binds
  abstract fun webProfileApi(api: FakeWebProfileApi): WebProfileApi
}
