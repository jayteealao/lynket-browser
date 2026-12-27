/*
 *
 *  Lynket
 *
 *  Copyright (C) 2022 Arunkumar
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

// Phase 7: Converted from Java to Kotlin

package arun.com.chromer.util.parser

import androidx.annotation.WorkerThread
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * Created by Arunkumar on 16/02/17.
 * An utility class to fetch a website as [String].
 * Adapted from https://github.com/karussell/snacktory by Peter Karich
 */
internal object WebsiteUtilities {

  private const val ACCEPT = "application/xml,application/xhtml+xml,text/html;q=0.9,text/plain;q=0.8,image/png,*/*;q=0.5"

  // We will spoof as an iPad so that websites properly expose their shortcut icon. Even Google.com
  // does not provide bigger icons when we go as Android.
  private const val USER_AGENT = "Mozilla/5.0 (iPad; CPU OS 6_0 like Mac OS X) AppleWebKit/536.26 (KHTML, like Gecko) Version/6.0 Mobile/10A5376e Safari/8536.25"

  @WorkerThread
  @Throws(IOException::class)
  fun headString(url: String): String {
    val urlConnection = createUrlConnection(url, 10000)
    urlConnection.instanceFollowRedirects = true
    val inputStream = BufferedInputStream(unpacked(urlConnection))
    val charset = PageCharset.of(urlConnection.contentType, firstBytes(inputStream, PageCharset.SNIFF_BYTES))
    val result = Converter().grabHeadTag(inputStream, charset)
    urlConnection.disconnect()
    try {
      inputStream.close()
    } catch (ignored: Exception) {
    }
    return result
  }

  /**
   * Up to [count] bytes from the start of [input], which is left where it was. One read may give
   * fewer bytes than are on the way, so this reads until it has [count] or the body ends. A body
   * that breaks off after some bytes gives those: the read of the head meets the same end and keeps
   * what arrived.
   *
   * @throws IOException when the body breaks off before its first byte
   */
  @Throws(IOException::class)
  private fun firstBytes(input: BufferedInputStream, count: Int): ByteArray {
    input.mark(count)
    val bytes = ByteArray(count)
    var read = 0
    try {
      while (read < count) {
        val n = input.read(bytes, read, count - read)
        if (n < 0) break
        read += n
      }
    } catch (e: IOException) {
      if (read == 0) throw e
    }
    input.reset()
    return bytes.copyOf(read)
  }

  /**
   * The body of [connection], unpacked as its `Content-Encoding` says. Servers send `deflate` in
   * both forms that are in use: the zlib form that the standard names, and raw deflate data. The
   * first two bytes tell them apart: a zlib header has compression method 8 in its low bits, and
   * the two bytes read as one number are a multiple of 31.
   */
  @Throws(IOException::class)
  private fun unpacked(connection: HttpURLConnection): InputStream {
    val encoding = connection.contentEncoding
    return when {
      encoding.equals("gzip", ignoreCase = true) -> GZIPInputStream(connection.inputStream)
      encoding.equals("deflate", ignoreCase = true) -> {
        val body = BufferedInputStream(connection.inputStream)
        body.mark(2)
        val first = body.read()
        val second = body.read()
        body.reset()
        val zlib = first >= 0 && second >= 0 && (first and 0x0F) == 8 && ((first shl 8) or second) % 31 == 0
        InflaterInputStream(body, Inflater(!zlib))
      }
      else -> connection.inputStream
    }
  }

  fun unShortenUrl(url: String): String {
    val maxRedirects = 3
    var unShortenedUrl = url
    var currentUrl = url
    for (i in 0 until maxRedirects) {
      currentUrl = getRedirectUrl(currentUrl)
      Timber.d("Redirect: %s", currentUrl)
      if (currentUrl.equals(unShortenedUrl, ignoreCase = true)) {
        return unShortenedUrl
      }
      unShortenedUrl = currentUrl
    }
    return unShortenedUrl
  }

  private fun getRedirectUrl(url: String): String {
    var conn: HttpURLConnection? = null
    try {
      conn = createUrlConnection(url, 10000)
      conn.instanceFollowRedirects = false
      conn.requestMethod = "HEAD"
      conn.connect()
      val responseCode = conn.responseCode
      if (responseCode >= 300 && responseCode < 400) {
        return useDomainOfFirstArg4Second(url, conn.getHeaderField("Location"))
      } else if (responseCode >= 200 && responseCode < 300) {
        return url
      }
    } catch (ex: Exception) {
      return url
    } finally {
      conn?.disconnect()
    }
    return url
  }

  private fun useDomainOfFirstArg4Second(urlForDomain: String, path: String): String {
    var modifiedPath = path
    if (modifiedPath.startsWith("http"))
      return modifiedPath

    if ("favicon.ico" == modifiedPath)
      modifiedPath = "/favicon.ico"

    if (modifiedPath.startsWith("//")) {
      // wikipedia special case, see tests
      return if (urlForDomain.startsWith("https:"))
        "https:$modifiedPath"
      else
        "http:$modifiedPath"
    } else if (modifiedPath.startsWith("/")) {
      return "http://" + extractHost(urlForDomain) + modifiedPath
    } else if (modifiedPath.startsWith("../")) {
      var modifiedUrlForDomain = urlForDomain
      val slashIndex = modifiedUrlForDomain.lastIndexOf("/")
      if (slashIndex > 0 && slashIndex + 1 < modifiedUrlForDomain.length)
        modifiedUrlForDomain = modifiedUrlForDomain.substring(0, slashIndex + 1)
      return modifiedUrlForDomain + modifiedPath
    }
    return modifiedPath
  }

  private fun extractHost(url: String): String {
    return extractDomain(url, false)
  }

  private fun extractDomain(url: String, aggressive: Boolean): String {
    var modifiedUrl = url
    if (modifiedUrl.startsWith("http://"))
      modifiedUrl = modifiedUrl.substring("http://".length)
    else if (modifiedUrl.startsWith("https://"))
      modifiedUrl = modifiedUrl.substring("https://".length)

    if (aggressive) {
      if (modifiedUrl.startsWith("www."))
        modifiedUrl = modifiedUrl.substring("www.".length)

      // strip mobile from start
      if (modifiedUrl.startsWith("m."))
        modifiedUrl = modifiedUrl.substring("m.".length)
    }

    val slashIndex = modifiedUrl.indexOf("/")
    if (slashIndex > 0)
      modifiedUrl = modifiedUrl.substring(0, slashIndex)

    return modifiedUrl
  }

  /**
   * Provides a [HttpURLConnection] instance for the given url and timeout
   *
   * @param urlAsStr Url to create a connection for.
   * @param timeout  Timeout
   * @return [HttpURLConnection] instance.
   * @throws IOException
   */
  @Throws(IOException::class)
  private fun createUrlConnection(urlAsStr: String, timeout: Int): HttpURLConnection {
    val url = URL(urlAsStr)
    //using proxy may increase latency
    val urlConnection = url.openConnection() as HttpURLConnection
    urlConnection.setRequestProperty("User-Agent", USER_AGENT)
    urlConnection.setRequestProperty("Accept", ACCEPT)
    // suggest respond to be gzipped or deflated (which is just another compression)
    // http://stackoverflow.com/q/3932117
    urlConnection.setRequestProperty("Accept-Encoding", "gzip, deflate")
    urlConnection.connectTimeout = timeout
    urlConnection.readTimeout = timeout
    return urlConnection
  }

  private class Converter {

    /**
     * Reads the lines from the `<head>` tag to `</head>`, in any case. A page that breaks off
     * inside its head gives the whole lines that arrived. HTML lets a page leave out its head tag
     * (the parser makes the head itself), so a page with text but no head tag gives all of its
     * text, for the extractor to find the title in.
     *
     * @throws IOException when the page gives no text, cannot be unpacked, or breaks off before
     * a whole line of its head arrived
     */
    @Throws(IOException::class)
    fun grabHeadTag(inputStream: InputStream, charset: Charset): String {
      val head = StringBuilder()
      val text = StringBuilder()
      try {
        val reader = BufferedReader(InputStreamReader(inputStream, charset))
        var insideHead = false
        while (true) {
          val line = reader.readLine() ?: break
          if (!insideHead && HEAD_START.containsMatchIn(line)) insideHead = true
          if (insideHead) head.append(line) else text.append(line).append('\n')
          if (insideHead && HEAD_END.containsMatchIn(line)) break
        }
      } catch (e: IOException) {
        if (head.isEmpty()) throw e
        Timber.e(e, "The page broke off inside its head")
      }
      if (head.isNotEmpty()) return head.toString()
      if (text.isNotBlank()) return text.toString()
      throw IOException("The page gave no text")
    }

    private companion object {
      /** `<head>`, `<HEAD lang=en>` or `<head` at the end of a line, but not `<header>`. */
      val HEAD_START = Regex("""<head(?=[\s>/]|$)""", RegexOption.IGNORE_CASE)
      val HEAD_END = Regex("</head", RegexOption.IGNORE_CASE)
    }
  }
}
