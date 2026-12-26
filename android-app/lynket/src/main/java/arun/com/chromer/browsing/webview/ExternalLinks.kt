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

import android.content.Intent
import android.net.Uri
import arun.com.chromer.tabs.dropIncognitoMark

/** What a link a page follows leads to. */
internal sealed interface PageLink {
  /** A link the WebView loads itself. */
  data object Web : PageLink

  /** A web address an app link names, loaded in the same page. */
  data class LoadHere(val url: String) : PageLink

  /** A link for another app: mail, phone, a store or an app's own link. */
  data class OtherApp(val intent: Intent, val fallbackUrl: String?) : PageLink

  /** A link nothing may open: a file, a content address, Lynket's own screens, or a broken one. */
  data object Refused : PageLink
}

/** Schemes the WebView handles itself. */
private val WEB_VIEW_SCHEMES = setOf("http", "https", "about", "data", "blob", "javascript")

/** Schemes never handed out: they name files of this app or of the phone. */
private val LOCAL_SCHEMES = setOf("file", "content")

/** The flags that would grant another app access to Lynket's files. */
private const val GRANT_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or
  Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
  Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
  Intent.FLAG_GRANT_PREFIX_URI_PERMISSION

private const val FALLBACK_URL = "browser_fallback_url"

/**
 * What [url], followed by a page, leads to. An app link is made safe to start: it is opened as a
 * browser would (category browsable), with no component, selector or grant flag, and with none of
 * Lynket's own marks or extras. A link that names Lynket itself ([ownPackage]) is refused, as it
 * could reach screens that are not exported. An `intent:` link whose address is a web one and
 * that names no app loads in the same page, so it keeps the page's privacy.
 */
internal fun pageLink(url: String, ownPackage: String): PageLink {
  val scheme = url.substringBefore(':', "").lowercase()
  if (scheme in WEB_VIEW_SCHEMES) return PageLink.Web
  if (scheme.isEmpty() || scheme in LOCAL_SCHEMES) return PageLink.Refused
  // A page writes the link, so anything in it may be broken: a link that does not parse, or whose
  // extras cannot be read, is refused.
  return try {
    appLink(url, scheme, ownPackage)
  } catch (e: Exception) {
    PageLink.Refused
  }
}

/** Whether the WebView loads [url] itself; no other link is parsed unless the person tapped it. */
internal fun loadedByWebView(url: String): Boolean = url.substringBefore(':', "").lowercase() in WEB_VIEW_SCHEMES

private fun appLink(url: String, scheme: String, ownPackage: String): PageLink {
  val intent = if (scheme == "intent") {
    Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
  } else {
    Intent(Intent.ACTION_VIEW, Uri.parse(url))
  }
  fun lynket(pkg: String?) = pkg != null && (pkg == ownPackage || pkg == LYNKET || pkg.startsWith(LYNKET_NAMESPACE))
  if (lynket(intent.`package`) || lynket(intent.component?.packageName) || lynket(intent.selector?.`package`)) {
    return PageLink.Refused
  }
  val dataScheme = intent.data?.scheme?.lowercase()
  if (dataScheme in LOCAL_SCHEMES) return PageLink.Refused
  // A link that names neither an address with a scheme nor an app has nothing to open.
  if (dataScheme.isNullOrEmpty() && intent.`package` == null) return PageLink.Refused
  val fallback = intent.getStringExtra(FALLBACK_URL)?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
  intent.apply {
    component = null
    selector = null
    // Intent.removeFlags needs Android 8; the app runs from Android 7.
    flags = flags and GRANT_FLAGS.inv()
    addCategory(Intent.CATEGORY_BROWSABLE)
    dropIncognitoMark()
    extras?.keySet()?.filter { it.startsWith(ownPackage) || it.startsWith(LYNKET_NAMESPACE) }?.forEach(::removeExtra)
    categories?.filter { it.startsWith(LYNKET_NAMESPACE) }?.forEach(::removeCategory)
  }
  // A web address that names no app would reach a browser, Lynket included, without the page's
  // privacy: it loads in the same page.
  if ((dataScheme == "http" || dataScheme == "https") && intent.`package` == null) {
    return PageLink.LoadHere(intent.dataString!!)
  }
  return PageLink.OtherApp(intent, fallback)
}

/** Lynket's package and the prefix of its builds, extras and categories, whatever the build. */
private const val LYNKET = "arun.com.chromer"
private const val LYNKET_NAMESPACE = "$LYNKET."
