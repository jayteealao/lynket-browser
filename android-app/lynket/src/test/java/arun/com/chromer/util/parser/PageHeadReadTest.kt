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

package arun.com.chromer.util.parser

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.data.website.stores.WebsiteNetworkStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The details of a page are read from its head as a browser reads them, through the store that
 * web heads and History use, from a server on the loopback address.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class PageHeadReadTest {

  private val store = WebsiteNetworkStore(ApplicationProvider.getApplicationContext())
  private val servers = mutableListOf<PageServer>()

  @After
  fun stopTheServers() {
    servers.forEach { it.close() }
  }

  private fun serve(server: PageServer): PageServer = server.also { servers += it }

  private fun read(server: PageServer, path: String = "/article"): Website? = runBlocking {
    store.getWebsite(serve(server).url(path)).first()
  }

  @Test(timeout = 30_000)
  fun aUtf8PageWhoseAnswerNamesNoCharsetKeepsItsTitle() {
    val page = "<html>\n<head>\n<meta charset=\"utf-8\">\n<title>Café 東京</title>\n</head>\n<body></body></html>\n"

    val website = read(PageServer.page("text/html", page))

    assertThat(website?.title).isEqualTo("Café 東京")
  }

  @Test(timeout = 30_000)
  fun aUtf8PageWithNoMetaCharsetKeepsItsTitle() {
    val page = "<html>\n<head>\n<title>Café 東京</title>\n</head>\n</html>\n"

    val website = read(PageServer.page("text/html", page))

    assertThat(website?.title).isEqualTo("Café 東京")
  }
}
