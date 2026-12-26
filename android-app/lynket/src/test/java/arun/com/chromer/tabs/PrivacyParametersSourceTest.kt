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

package arun.com.chromer.tabs

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File

/**
 * Every call that opens or stores a link says whether the link is private: its function takes a
 * `privacy: Privacy` with no default, so Kotlin refuses a call that leaves it out. No function or
 * constructor of the app gives a privacy a default, and no app code gives an incognito flag a
 * default, apart from the state holders listed below with their reasons.
 */
class PrivacyParametersSourceTest {

  private val main = File("src/main/java")
  private val roots = listOf(main, File("src/debug/java"))

  @Test
  fun everyCallThatOpensOrStoresALinkTakesAPrivacyWithNoDefault() {
    val faults = REQUIRED.flatMap { (path, names) ->
      val file = File(main, path)
      if (!file.isFile) return@flatMap listOf("$path: file not found")
      val text = file.readText()
      names.flatMap { name ->
        val lists = declaredParameterLists(text, name)
        if (lists.isEmpty()) return@flatMap listOf("$path: no declaration of $name")
        lists.mapNotNull { params ->
          val parameters = topLevel(params)
          when {
            parameters.none { PRIVACY_REQUIRED.matches(it.trim()) } -> "$path: $name($params) takes no privacy: Privacy without a default"
            parameters.any { INCOGNITO_PARAMETER.containsMatchIn(it) } -> "$path: $name($params) still takes an incognito flag"
            else -> null
          }
        }
      }
    }

    assertWithMessage("open and store calls that can leave out the privacy").that(faults).isEmpty()
  }

  @Test
  fun noFunctionOrConstructorGivesAPrivacyADefault() {
    val defaults = sourceFiles().flatMap { (path, text) ->
      PARAMETER_LIST_START.findAll(text).flatMap { start ->
        val open = start.range.last
        val params = text.substring(open + 1, closingParen(text, open))
        topLevel(params).filter { PRIVACY_DEFAULT.containsMatchIn(it) }.map { "$path: ${it.trim()}" }
      }.toList()
    }

    assertWithMessage("defaulted privacy parameters").that(defaults - PRIVACY_DEFAULT_ALLOWED).isEmpty()
    assertWithMessage("allowed privacy defaults that no longer exist").that(PRIVACY_DEFAULT_ALLOWED - defaults.toSet()).isEmpty()
  }

  @Test
  fun noAppCodeGivesAnIncognitoFlagADefaultOutsideTheStateHolders() {
    val defaults = sourceFiles().flatMap { (path, text) ->
      text.lines().filter { INCOGNITO_DEFAULT.containsMatchIn(it) }.map { path to it.trim() }
    }
    val allowed = { found: Pair<String, String> -> INCOGNITO_DEFAULT_ALLOWED.any { it.path == found.first && it.line in found.second } }

    assertWithMessage("incognito flags with a default; take a Privacy with no default")
      .that(defaults.filterNot(allowed).map { (path, line) -> "$path: $line" })
      .isEmpty()
    val unused = INCOGNITO_DEFAULT_ALLOWED.filter { entry -> defaults.none { it.first == entry.path && entry.line in it.second } }
    assertWithMessage("allowed incognito defaults that no longer exist").that(unused).isEmpty()
  }

  @Test
  fun theScanSeesAFunctionThatDefaultsItsIncognitoFlagOrItsPrivacy() {
    val flag = "fun openLink(url: String, incognito: Boolean = false) {}"
    val privacy = "fun openLink(url: String, privacy: Privacy = Privacy.Normal) {}"
    val nullable = "fun openLink(url: String, privacy: Privacy? = null) {}"

    assertThat(INCOGNITO_DEFAULT.containsMatchIn(flag)).isTrue()
    for (source in listOf(privacy, nullable)) {
      val start = PARAMETER_LIST_START.find(source)!!.range.last
      assertThat(topLevel(source.substring(start + 1, closingParen(source, start))).any { PRIVACY_DEFAULT.containsMatchIn(it) }).isTrue()
    }
    // A property and an expression body are no parameter defaults.
    for (source in listOf("private val privacy: Privacy = savedState.privacy()", "fun Intent.privacy(): Privacy = Privacy.of(true)")) {
      val params = PARAMETER_LIST_START.findAll(source).flatMap { start ->
        topLevel(source.substring(start.range.last + 1, closingParen(source, start.range.last)))
      }
      assertThat(params.none { PRIVACY_DEFAULT.containsMatchIn(it) }).isTrue()
    }
  }

  private fun sourceFiles(): List<Pair<String, String>> {
    val files = roots.filter { it.isDirectory }.flatMap { root ->
      root.walk().filter { it.isFile && it.extension == "kt" }.map { it.relativeTo(root).invariantSeparatorsPath to it.readText() }.toList()
    }
    assertWithMessage("source files scanned").that(files.size).isGreaterThan(100)
    return files
  }

  /** The parameter lists of each declaration of [name] (a function, or a composable). */
  private fun declaredParameterLists(text: String, name: String): List<String> =
    Regex("""\bfun\s+(?:<[^>]*>\s*)?(?:[\w.<>?]+\.)?${Regex.escape(name)}\s*\(""").findAll(text).map { match ->
      val open = match.range.last
      text.substring(open + 1, closingParen(text, open))
    }.toList()

  private fun closingParen(text: String, open: Int): Int {
    var depth = 0
    for (i in open until text.length) {
      when (text[i]) {
        '(' -> depth++
        ')' -> if (--depth == 0) return i
      }
    }
    return text.length
  }

  /** The parameters of a list, split at the commas outside brackets. */
  private fun topLevel(params: String): List<String> {
    val parts = mutableListOf<String>()
    var depth = 0
    var start = 0
    params.forEachIndexed { i, c ->
      when (c) {
        '(', '<', '[', '{' -> depth++
        ')', ']', '}' -> depth--
        // The arrow of a function type is no closing bracket.
        '>' -> if (i == 0 || params[i - 1] != '-') depth--
        ',' -> if (depth == 0) {
          parts += params.substring(start, i)
          start = i + 1
        }
      }
    }
    parts += params.substring(start)
    return parts.filter { it.isNotBlank() }
  }

  private data class Allowed(val path: String, val line: String, val reason: String)

  private companion object {
    /** A parameter `privacy: Privacy` with no default (annotations and a `val` before it are fine). */
    val PRIVACY_REQUIRED = Regex("""(?s)(?:@[\w.:]+(?:\([^)]*\))?\s+)*(?:(?:val|var)\s+)?privacy\s*:\s*Privacy\s*""")
    val INCOGNITO_PARAMETER = Regex("""\bincognito\s*:""")
    val PRIVACY_DEFAULT = Regex(""":\s*Privacy\??\s*=""")
    val INCOGNITO_DEFAULT = Regex("""\b(?:is)?[iI]ncognito\w*\s*:\s*Boolean\??\s*=""")

    /** Where a parameter list starts: a function, a constructor, or a class's primary constructor. */
    val PARAMETER_LIST_START = Regex("""\bfun\b[^({=\n]*\(|\bconstructor\s*\(|\bclass\s+\w+[^({=\n]*\(""")

    val REQUIRED = listOf(
      "arun/com/chromer/tabs/TabsManager.kt" to listOf(
        "openUrl", "openBrowsingTab", "openArticle", "openNewTab", "openWebHeads", "openRefusedBubble",
        "openOverlayRefused", "minimizeTabByUrl", "shouldUseWebView",
      ),
      "arun/com/chromer/bubbles/FloatingBubble.kt" to listOf("openBubble"),
      "arun/com/chromer/browsing/customtabs/CustomTabs.kt" to listOf("forUrl", "openUri"),
      "arun/com/chromer/browsing/customtabs/bottombar/BottomBarManager.kt" to listOf("getOnClickPendingIntent"),
      "arun/com/chromer/browsing/webview/EmbeddableWebViewActivity.kt" to listOf("fullWindowIntent"),
      "arun/com/chromer/data/website/WebsiteRepository.kt" to listOf(
        "getWebsite", "getWebsiteWithoutHistory", "lookUpWebsite", "fetchWebsite", "getWebsiteColorSync", "saveWebColor",
        "getWebsiteIconAndColor", "getWebsiteRoundIconAndColor", "getWebsiteIconWithPlaceholderAndColor",
      ),
      "arun/com/chromer/data/website/stores/WebsiteStore.kt" to listOf(
        "getWebsiteIconAndColor", "getWebsiteRoundIconAndColor", "getWebsiteIconWithPlaceholderAndColor",
      ),
      "arun/com/chromer/util/image/WebsiteIconLoader.kt" to listOf("favicon", "loadFavicon", "iconWithPlaceholder", "loadIconWithPlaceholder"),
      "arun/com/chromer/util/image/IncognitoImages.kt" to listOf("keepOnDiskUnless", "rememberImageModel"),
      "arun/com/chromer/browsing/icons/WebsiteIconsProvider.kt" to listOf("getBubbleIconAndColor"),
      "arun/com/chromer/data/webarticle/WebArticleRepository.kt" to listOf("getWebArticle"),
      "arun/com/chromer/browsing/article/ArticlePreloader.kt" to listOf("preloadArticle", "preloadArticleSuspend"),
      "arun/com/chromer/browsing/backgroundloading/BackgroundLoadingStrategy.kt" to listOf("prepare"),
      "arun/com/chromer/browsing/BrowsingViewModel.kt" to listOf("loadWebSiteDetails"),
      "arun/com/chromer/browsing/article/BrowsingArticleViewModel.kt" to listOf("load"),
      "arun/com/chromer/browsing/amp/AmpResolverViewModel.kt" to listOf("start"),
      "arun/com/chromer/ui/components/SiteAvatar.kt" to listOf("SiteAvatar"),
      "arun/com/chromer/ui/reader/ReaderScreen.kt" to listOf("ReaderScreen"),
      "arun/com/chromer/ui/reader/ImageViewerScreen.kt" to listOf("ImageViewerScreen"),
    )

    /** The task search, where no privacy means a task of either mode; it opens nothing. */
    val PRIVACY_DEFAULT_ALLOWED = setOf("arun/com/chromer/tabs/DefaultTabsManager.kt: privacy: Privacy? = null")

    /** State that holds a mode already decided upstream; the calls that read it convert with Privacy.of. */
    val INCOGNITO_DEFAULT_ALLOWED = listOf(
      Allowed("arun/com/chromer/tabs/TabsManager.kt", "val incognito: Boolean = false", "a tab read from a task; the task search sets it"),
      Allowed("arun/com/chromer/bubbles/BubbleIds.kt", "fun bubbleNotificationId(url: String, incognito: Boolean = false)", "the id of a bubble; every app call gives the mode, tests rely on the default"),
      Allowed("arun/com/chromer/bubbles/BubbleIds.kt", "fun bubbleConversationId(url: String, incognito: Boolean = false)", "the id of a bubble; every app call gives the mode, tests rely on the default"),
      Allowed("arun/com/chromer/bubbles/webheads/motion/WebHeadsController.kt", "class WebHeadState(", "the state of a head, made by the service from the mode of its link"),
      Allowed("arun/com/chromer/bubbles/webheads/motion/WebHeadsController.kt", "fun add(url: String, fromAmp: Boolean = false, incognito: Boolean = false)", "adds a head with the mode of its link"),
      Allowed("arun/com/chromer/browsing/BrowsingActivity.kt", "var incognito: Boolean = false", "the mode of the screen, read from its intent when it starts"),
      Allowed("arun/com/chromer/history/ModernHistoryViewModel.kt", "val incognito: Boolean = false", "the History screen's switch state, not a link"),
      Allowed("arun/com/chromer/data/common/App.kt", "var incognito: Boolean = false", "the per-app rule that a person sets"),
      Allowed("arun/com/chromer/data/preferences/UserPreferencesRepository.kt", "val incognitoMode: Boolean = false", "a setting, not a link"),
    )
  }
}
