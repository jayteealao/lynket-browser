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

import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * A web server on the loopback address for tests. Each connection is answered on its own daemon
 * thread by [answer], which gets the method and the path of the request and writes the whole
 * answer, status line and headers included. [written] counts the bytes that reached the socket,
 * so a test can tell how much of an endless answer the reader took.
 */
internal class PageServer(
  private val answer: PageServer.(method: String, path: String, out: OutputStream) -> Unit,
) : AutoCloseable {

  private val listening = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
  private val sockets = mutableListOf<Socket>()
  val written = AtomicLong()
  val port: Int get() = listening.localPort

  fun url(path: String) = "http://127.0.0.1:$port$path"

  init {
    thread(isDaemon = true) {
      while (!listening.isClosed) {
        val socket = runCatching { listening.accept() }.getOrNull() ?: continue
        synchronized(sockets) { sockets += socket }
        // A small send buffer, so the count of written bytes is close to what the reader took.
        socket.sendBufferSize = 8 * 1024
        thread(isDaemon = true) {
          runCatching {
            socket.use {
              val request = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
              val requestLine = request.readLine() ?: return@use
              while (!request.readLine().isNullOrEmpty()) {
                // Skip the request headers.
              }
              val out = CountingStream(it.getOutputStream())
              answer(requestLine.substringBefore(' '), requestLine.split(' ').getOrElse(1) { "/" }, out)
              out.flush()
            }
          }
        }
      }
    }
  }

  override fun close() {
    listening.close()
    synchronized(sockets) { sockets.forEach { runCatching { it.close() } } }
  }

  private inner class CountingStream(private val out: OutputStream) : OutputStream() {
    override fun write(b: Int) {
      out.write(b)
      written.incrementAndGet()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
      out.write(b, off, len)
      written.addAndGet(len.toLong())
    }

    override fun flush() = out.flush()
  }

  companion object {
    /** The status line and headers of an answer that closes its connection when done. */
    fun head(status: String = "200 OK", headers: List<String>): ByteArray =
      (listOf("HTTP/1.1 $status") + headers + "Connection: close" + "" + "")
        .joinToString("\r\n").toByteArray(Charsets.ISO_8859_1)

    /** A server that answers every GET with [body] and the given [contentType] (none when null). */
    fun page(contentType: String?, body: ByteArray) = PageServer { method, _, out ->
      out.write(head(headers = listOfNotNull(contentType?.let { "Content-Type: $it" }, "Content-Length: ${body.size}")))
      if (method != "HEAD") out.write(body)
    }

    fun page(contentType: String?, body: String) = page(contentType, body.toByteArray(Charsets.UTF_8))
  }
}
