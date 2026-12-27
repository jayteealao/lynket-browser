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
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A redirect is followed to the address a browser would load: relative locations keep their base. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class RedirectLocationTest {

  private var server: PageServer? = null

  @After
  fun stopTheServer() {
    server?.close()
  }

  /** Answers each path in [redirects] with a 302 to its location, and any other path with 200. */
  private fun redirecting(redirects: Map<String, String>) = PageServer { _, path, out ->
    val location = redirects[path]
    out.write(
      if (location != null) {
        PageServer.head("302 Found", listOf("Location: $location", "Content-Length: 0"))
      } else {
        PageServer.head(headers = listOf("Content-Type: text/html", "Content-Length: 0"))
      },
    )
  }.also { server = it }

  @Test(timeout = 30_000)
  fun aBareRelativeLocationIsResolvedAgainstTheDirectoryOfTheAddress() {
    val server = redirecting(mapOf("/dir/a" to "en/index"))

    assertThat(WebsiteUtilities.unShortenUrl(server.url("/dir/a"))).isEqualTo(server.url("/dir/en/index"))
  }

  @Test(timeout = 30_000)
  fun aRootRelativeLocationKeepsSchemeHostAndPort() {
    val server = redirecting(mapOf("/a" to "/login?token=abc"))

    assertThat(WebsiteUtilities.unShortenUrl(server.url("/a"))).isEqualTo(server.url("/login?token=abc"))
  }

  @Test(timeout = 30_000)
  fun aLocationThatIsNotAWebAddressIsNotFollowed() {
    val server = redirecting(mapOf("/file" to "file:///data/data/secret", "/app" to "intent://scan/#Intent;scheme=zxing;end"))

    assertThat(WebsiteUtilities.unShortenUrl(server.url("/file"))).isEqualTo(server.url("/file"))
    assertThat(WebsiteUtilities.unShortenUrl(server.url("/app"))).isEqualTo(server.url("/app"))
  }

  @Test
  fun anHttpsAddressStaysHttpsForEveryLocationWithoutAScheme() {
    assertThat(WebsiteUtilities.resolveLocation("https://example.com/a", "/login?token=abc"))
      .isEqualTo("https://example.com/login?token=abc")
    assertThat(WebsiteUtilities.resolveLocation("https://example.com/dir/a", "en/index"))
      .isEqualTo("https://example.com/dir/en/index")
    assertThat(WebsiteUtilities.resolveLocation("https://example.com/a", "//cdn.example.org/x"))
      .isEqualTo("https://cdn.example.org/x")
    assertThat(WebsiteUtilities.resolveLocation("https://example.com:8443/a/b", "../c"))
      .isEqualTo("https://example.com:8443/c")
  }

  @Test
  fun anAbsoluteWebLocationIsKeptAsSent() {
    assertThat(WebsiteUtilities.resolveLocation("https://example.com/a", "http://other.example.org/b"))
      .isEqualTo("http://other.example.org/b")
  }

  @Test
  fun aMissingOrForeignLocationGivesTheBase() {
    assertThat(WebsiteUtilities.resolveLocation("https://example.com/a", null)).isEqualTo("https://example.com/a")
    assertThat(WebsiteUtilities.resolveLocation("https://example.com/a", "")).isEqualTo("https://example.com/a")
    assertThat(WebsiteUtilities.resolveLocation("https://example.com/a", "file:///etc/hosts")).isEqualTo("https://example.com/a")
    assertThat(WebsiteUtilities.resolveLocation("https://example.com/a", "intent://x#Intent;end")).isEqualTo("https://example.com/a")
    assertThat(WebsiteUtilities.resolveLocation("https://example.com/a", "market://details?id=x")).isEqualTo("https://example.com/a")
  }
}
