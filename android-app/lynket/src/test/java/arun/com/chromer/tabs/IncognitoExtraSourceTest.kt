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
 * The incognito mark has one reader and writer: no app code names the incognito extra or the
 * incognito category outside it, so no call can read or write the mark its own way.
 */
class IncognitoExtraSourceTest {

  private val roots = listOf(File("src/main/java"), File("src/debug/java"))
  private val mark = "arun/com/chromer/tabs/IncognitoMark.kt"
  private val constants = "arun/com/chromer/shared/Constants.kt"

  @Test
  fun noAppCodeNamesTheMarkOutsideItsOneReaderAndWriter() {
    val files = roots.filter { it.isDirectory }.flatMap { root ->
      root.walk().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.map { root to it }.toList()
    }
    assertWithMessage("source files scanned").that(files.size).isGreaterThan(100)

    val uses = files
      .filter { (root, file) -> file.relativeTo(root).invariantSeparatorsPath != mark }
      .flatMap { (root, file) ->
        val path = file.relativeTo(root).invariantSeparatorsPath
        file.readLines().mapIndexedNotNull { index, line ->
          val definition = path == constants && DEFINITION in line
          if (!definition && NAMES.any { it in line }) "$path:${index + 1}: ${line.trim()}" else null
        }
      }

    assertWithMessage("uses of the incognito mark; read and write it through IncognitoMark.kt").that(uses).isEmpty()
  }

  @Test
  fun theOneReaderAndWriterNamesTheExtra() {
    val text = File(roots.first(), mark).readText()

    assertThat(text).contains("EXTRA_KEY_INCOGNITO")
    assertThat(text).contains("CATEGORY_INCOGNITO")
  }

  private companion object {
    const val DEFINITION = "const val EXTRA_KEY_INCOGNITO = \"EXTRA_KEY_INCOGNITO\""
    // The names of the extra and the category, and the category's own string.
    val NAMES = listOf("EXTRA_KEY_INCOGNITO", "CATEGORY_INCOGNITO", "arun.com.chromer.category.INCOGNITO")
  }
}
