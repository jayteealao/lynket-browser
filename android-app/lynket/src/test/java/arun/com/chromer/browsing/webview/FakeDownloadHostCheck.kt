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
import javax.inject.Inject
import javax.inject.Singleton

/** The host check for JVM tests: no network. [stays] is its answer; [asked] lists the addresses it was asked about. */
@Singleton
class FakeDownloadHostCheck @Inject constructor() : DownloadHostCheck {
  @Volatile
  var stays = true
  val asked = java.util.concurrent.CopyOnWriteArrayList<String>()

  override fun staysOnHost(url: String, userAgent: String?, cookies: String): Boolean {
    asked += url
    return stays
  }
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [DownloadHostCheckModule::class])
abstract class TestDownloadHostCheckModule {
  @Binds
  abstract fun downloadHostCheck(check: FakeDownloadHostCheck): DownloadHostCheck
}
