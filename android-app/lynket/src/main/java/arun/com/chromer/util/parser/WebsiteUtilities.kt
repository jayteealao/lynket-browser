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
import java.io.UnsupportedEncodingException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipException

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
    val inputStream = unpacked(urlConnection)
    val enc = Converter.extractEncoding(urlConnection.contentType)
    val result = Converter(url).grabHeadTag(inputStream, enc)
    urlConnection.disconnect()
    try {
      inputStream.close()
    } catch (ignored: Exception) {
    }
    return result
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

  private class Converter(private val url: String? = null) {

    private var encoding: String? = null

    /**
     * Reads the lines from `<head` to `</head>`. A page that breaks off inside its head gives the
     * whole lines that arrived.
     *
     * @throws IOException when the page breaks off before a whole line of its head arrived
     */
    @Throws(IOException::class)
    fun grabHeadTag(inputStream: InputStream, encoding: String?): String {
      this.encoding = encoding
      // Http 1.1. standard is iso-8859-1 not utf8 :(
      // but we force utf-8 as youtube assumes it ;)
      if (this.encoding.isNullOrEmpty())
        this.encoding = UTF8

      val headTagContents = StringBuilder()

      try {
        InputStreamReader(inputStream, encoding).use { inputStreamReader ->
          BufferedReader(inputStreamReader).use { bufferedReader ->
            var temp: String?
            var insideHeadTag = false
            while (bufferedReader.readLine().also { temp = it } != null) {
              if (temp!!.contains("<head")) {
                insideHeadTag = true
              }
              if (insideHeadTag) {
                headTagContents.append(temp)
              }
              if (temp!!.contains("</head>")) {
                // Exit
                break
              }
            }
          }
        }
      } catch (e: UnsupportedEncodingException) {
        // The page arrived, but names an unknown charset: it is a page without details.
        Timber.e(e)
      } catch (e: ZipException) {
        // The page arrived, but cannot be unpacked: it is a page without details too.
        Timber.e(e)
      } catch (e: IOException) {
        if (headTagContents.isEmpty()) throw e
        Timber.e(e)
      }
      return headTagContents.toString()
    }

    companion object {
      const val UTF8 = "UTF-8"
      const val ISO = "ISO-8859-1"

      /**
       * Tries to extract type of encoding for the given content type.
       *
       * @param contentType Content type gotten from [HttpURLConnection.getContentType]
       * @return
       */
      fun extractEncoding(contentType: String?): String {
        val values: Array<String> = if (contentType != null)
          contentType.split(";").toTypedArray()
        else
          emptyArray()
        var charset = ""

        for (value in values) {
          val trimmedValue = value.trim().lowercase()
          if (trimmedValue.startsWith("charset="))
            charset = trimmedValue.substring("charset=".length)
        }
        // http1.1 says ISO-8859-1 is the default charset
        if (charset.isEmpty())
          charset = ISO
        return charset
      }

    }
  }
}
