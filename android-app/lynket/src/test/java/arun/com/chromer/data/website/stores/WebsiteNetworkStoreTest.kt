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

package arun.com.chromer.data.website.stores

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.concurrent.thread

/** A page that cannot be read gives no website, so the lookup of a web head reports a failure. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class WebsiteNetworkStoreTest {

  private lateinit var server: ServerSocket
  private val store = WebsiteNetworkStore(ApplicationProvider.getApplicationContext())

  @Before
  fun startAServerThatHangsUp() {
    server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    thread(isDaemon = true) {
      while (!server.isClosed) {
        runCatching { server.accept().close() }
      }
    }
  }

  @After
  fun stopTheServer() {
    server.close()
  }

  @Test
  fun aPageWhoseServerHangsUpGivesNoWebsite() = runBlocking<Unit> {
    val url = "http://127.0.0.1:${server.localPort}/article"

    assertThat(store.getWebsite(url).first()).isNull()
  }

  @Test
  fun aPageOnAClosedPortGivesNoWebsite() = runBlocking<Unit> {
    val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }

    assertThat(store.getWebsite("http://127.0.0.1:$port/article").first()).isNull()
  }

  @Test
  fun aPageThatBreaksOffBeforeItsHeadGivesNoWebsite() = runBlocking<Unit> {
    serverThatBreaksOffAfter("<!doctype html>\n<html>\n").use { broken ->
      assertThat(store.getWebsite("http://127.0.0.1:${broken.localPort}/article").first()).isNull()
    }
  }

  @Test
  fun aPageThatBreaksOffInItsHeadKeepsTheDetailsReadSoFar() = runBlocking<Unit> {
    serverThatBreaksOffAfter("<html>\n<head><title>Example page</title>\n").use { broken ->
      val website = store.getWebsite("http://127.0.0.1:${broken.localPort}/article").first()

      assertThat(website?.title).isEqualTo("Example page")
    }
  }

  @Test
  fun aPageSentWithZlibDeflateKeepsItsDetails() = runBlocking<Unit> {
    // The zlib form of deflate, which the standard names.
    servePacked(Deflater()).use { whole ->
      val website = store.getWebsite("http://127.0.0.1:${whole.localPort}/article").first()

      assertThat(website?.title).isEqualTo("Example page")
    }
  }

  @Test
  fun aPageSentWithRawDeflateKeepsItsDetails() = runBlocking<Unit> {
    // Raw deflate data with no zlib header, which some servers send.
    servePacked(Deflater(Deflater.DEFAULT_COMPRESSION, true)).use { whole ->
      val website = store.getWebsite("http://127.0.0.1:${whole.localPort}/article").first()

      assertThat(website?.title).isEqualTo("Example page")
    }
  }

  @Test
  fun aPageThatCannotBeUnpackedIsAPageWithoutDetails() = runBlocking<Unit> {
    // Neither form of deflate.
    val packed = byteArrayOf(-1, -1, -1, -1)
    server("Content-Encoding: deflate\r\nContent-Length: ${packed.size}", packed).use { whole ->
      val url = "http://127.0.0.1:${whole.localPort}/article"

      val website = store.getWebsite(url).first()

      assertThat(website?.url).isEqualTo(url)
      assertThat(website?.title).isNull()
    }
  }

  private fun servePacked(deflater: Deflater): ServerSocket {
    val packed = ByteArrayOutputStream().also { bytes ->
      DeflaterOutputStream(bytes, deflater).use { it.write("<html>\n<head><title>Example page</title></head>\n".toByteArray()) }
    }.toByteArray()
    return server("Content-Encoding: deflate\r\nContent-Length: ${packed.size}", packed)
  }

  /** Answers each GET with [start] as the first chunk of a page, then closes without the last chunk. */
  private fun serverThatBreaksOffAfter(start: String): ServerSocket =
    server("Transfer-Encoding: chunked", "${start.length.toString(16)}\r\n$start\r\n".toByteArray())

  /** Answers each request with [headers], and a GET with [body] too, then closes the connection. */
  private fun server(headers: String, body: ByteArray): ServerSocket {
    val listening = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    thread(isDaemon = true) {
      while (!listening.isClosed) {
        runCatching {
          listening.accept().use { socket ->
            val request = socket.getInputStream().bufferedReader()
            val method = request.readLine().substringBefore(' ')
            while (!request.readLine().isNullOrEmpty()) Unit
            val head = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n$headers\r\nConnection: close\r\n\r\n"
            val output = socket.getOutputStream()
            output.write(head.toByteArray())
            if (method != "HEAD") output.write(body)
            output.flush()
          }
        }
      }
    }
    return listening
  }
}
