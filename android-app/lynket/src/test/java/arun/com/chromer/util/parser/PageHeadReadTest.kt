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
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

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

  @Test(timeout = 30_000)
  fun aQuotedCharsetStillGivesTitleIconAndColour() {
    val page = "<html>\n<head>\n<title>Café</title>\n<link rel=\"icon\" href=\"/i.png\">\n" +
      "<meta name=\"theme-color\" content=\"#0B6E4F\">\n</head>\n</html>\n"
    val server = serve(PageServer.page("text/html; charset=\"utf-8\"", page))

    val website = read(server)

    assertThat(website?.title).isEqualTo("Café")
    assertThat(website?.faviconUrl).isEqualTo(server.url("/i.png"))
    assertThat(website?.themeColor).isEqualTo("#0B6E4F")
  }

  @Test(timeout = 30_000)
  fun anUppercaseHeadTagIsRead() {
    val page = "<HTML>\n<HEAD>\n<TITLE>Shouting page</TITLE>\n</HEAD>\n<BODY></BODY>\n</HTML>\n"

    assertThat(read(PageServer.page("text/html", page))?.title).isEqualTo("Shouting page")
  }

  @Test(timeout = 30_000)
  fun aPageWithoutAHeadTagKeepsTheTitleOfItsText() {
    // HTML lets a page leave out its head tag; a <header> in the body is not a head.
    val page = "<!doctype html>\n<title>Plain page</title>\n<body>\n<header>Top</header>\n<p>Text</p>\n</body>\n"

    val website = read(PageServer.page("text/html", page))

    assertThat(website?.title).isEqualTo("Plain page")
  }

  @Test(timeout = 30_000)
  fun aPageWithOnlyAHeaderAndNoTitleIsAPageWithoutDetails() {
    val page = "<html>\n<body>\n<header>Top</header>\n<p>Text</p>\n</body>\n</html>\n"
    val server = serve(PageServer.page("text/html", page))

    val website = read(server)

    assertThat(website).isNotNull()
    assertThat(website?.url).isEqualTo(server.url("/article"))
  }

  @Test(timeout = 30_000)
  fun anEmptyPageIsAFailedRead() {
    assertThat(read(PageServer.page("text/html", ""))).isNull()
    assertThat(read(PageServer.page("text/html", "\n  \n"))).isNull()
  }

  @Test(timeout = 30_000)
  fun aTitleBrokenOverLinesKeepsItsWordsApart() {
    val page = "<html>\n<head>\n<title>Breaking\nnews</title>\n</head>\n</html>\n"

    assertThat(read(PageServer.page("text/html", page))?.title).isEqualTo("Breaking news")
  }

  @Test(timeout = 30_000)
  fun aTagBrokenOverLinesKeepsItsAttributesApart() {
    val page = "<html>\n<head>\n<title>Icon page</title>\n<link\nrel=\"icon\" href=\"/fav.png\">\n</head>\n</html>\n"
    val server = serve(PageServer.page("text/html", page))

    assertThat(read(server)?.faviconUrl).isEqualTo(server.url("/fav.png"))
  }

  /** Answers with [contentType] and then [start], then writes [chunk] until the reader hangs up. */
  private fun endless(contentType: String, start: String = "", chunk: ByteArray = ByteArray(8 * 1024) { 'a'.code.toByte() }) =
    PageServer { _, _, out ->
      out.write(PageServer.head(headers = listOf("Content-Type: $contentType")))
      out.write(start.toByteArray())
      while (true) out.write(chunk)
    }

  @Test(timeout = 30_000)
  fun anEndlessPageIsReadUpToItsSizeLimit() {
    val server = serve(endless("text/html"))
    val started = TimeSource.Monotonic.markNow()

    val website = read(server)

    assertThat(started.elapsedNow()).isLessThan(20.seconds)
    assertThat(website?.url).isEqualTo(server.url("/article"))
    // What the reader took, not what the server wrote: socket buffers hold some of that, and how
    // much differs per computer. The one more is the line break that ends the last line read.
    assertThat(WebsiteUtilities.headString(server.url("/article"))).hasLength(HeadLimits.DEFAULT.maxBytes + 1)
    // Nothing goes on reading after both reads gave their answer, so the server stops writing.
    val readsEnded = TimeSource.Monotonic.markNow()
    var before: Long
    do {
      assertThat(readsEnded.elapsedNow()).isLessThan(5.seconds)
      before = server.written.get()
      Thread.sleep(300)
    } while (server.written.get() != before)
  }

  @Test(timeout = 30_000)
  fun theReadTakesNoMoreThanItsSizeLimit() {
    val server = serve(endless("text/html"))

    val head = WebsiteUtilities.headString(server.url("/article"), HeadLimits(maxBytes = 16 * 1024, deadline = 15.seconds))

    // The bytes up to the limit, and the line break that ends the last line read.
    assertThat(head).hasLength(16 * 1024 + 1)
  }

  @Test(timeout = 30_000)
  fun anEndlessFileThatIsNotAPageIsNotRead() {
    val server = serve(endless("application/octet-stream"))

    val website = read(server)

    assertThat(website?.url).isEqualTo(server.url("/article"))
    assertThat(website?.title).isNull()
    // What the reader took, not what the server wrote (socket buffers hold some of that): a
    // reader that took the body would give back text, as theReadTakesNoMoreThanItsSizeLimit shows.
    assertThat(WebsiteUtilities.headString(server.url("/article"))).isNull()
  }

  @Test(timeout = 30_000)
  fun aPageThatTricklesIsReadUntilTheDeadline() {
    val server = serve(
      PageServer { _, _, out ->
        out.write(PageServer.head(headers = listOf("Content-Type: text/html")))
        out.write("<html><head>".toByteArray())
        out.flush()
        while (true) {
          out.write('a'.code)
          out.flush()
          Thread.sleep(200)
        }
      },
    )
    val started = TimeSource.Monotonic.markNow()

    val head = WebsiteUtilities.headString(server.url("/article"), HeadLimits(maxBytes = 16 * 1024, deadline = 1.seconds))

    assertThat(started.elapsedNow()).isLessThan(3.seconds)
    assertThat(head).startsWith("<html><head>")
  }

  @Test(timeout = 30_000)
  fun aPageThatNamesNoTypeIsStillRead() {
    val page = "<html>\n<head>\n<title>Untyped page</title>\n</head>\n</html>\n"

    assertThat(read(PageServer.page(null, page))?.title).isEqualTo("Untyped page")
  }

  private fun failing(status: String, contentType: String, body: String) = PageServer { method, _, out ->
    val bytes = body.toByteArray()
    out.write(PageServer.head(status, listOf("Content-Type: $contentType", "Content-Length: ${bytes.size}")))
    if (method != "HEAD") out.write(bytes)
  }

  @Test(timeout = 30_000)
  fun anErrorAnswerThatIsNotAPageIsAFailedRead() {
    assertThat(read(failing("503 Service Unavailable", "text/plain", "upstream connect error"))).isNull()
    assertThat(read(failing("404 Not Found", "application/json", "{\"error\":\"not found\"}"))).isNull()
  }
}
