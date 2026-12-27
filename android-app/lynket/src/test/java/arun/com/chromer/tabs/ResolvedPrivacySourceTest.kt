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
 * App-wide incognito is applied once, at the entry that a caller reaches, and only the result goes
 * on to the private helpers. A helper that applied it again, or that read the setting itself, would
 * make two mechanisms decide one fact, and a new entry that forgot the call would mix the modes.
 */
class ResolvedPrivacySourceTest {

  private val source = File("src/main/java/arun/com/chromer/tabs/DefaultTabsManager.kt").readText()

  @Test
  fun onlyTheEntriesACallerReachesApplyTheSetting() {
    val lines = source.lines()
    val callers = lines.mapIndexedNotNull { i, line ->
      if (CALL.containsMatchIn(line) && !DEFINITION.containsMatchIn(line)) enclosingFunction(lines, i) else null
    }

    assertThat(callers).isNotEmpty()
    val helpers = callers.filterNot { it.contains("override ") || it.contains("fun openUrlInternal(") }
    assertWithMessage("private helpers that apply full incognito again").that(helpers).isEmpty()
  }

  @Test
  fun theSettingIsReadInOnePlaceForTheMode() {
    val readers = source.lines().count { it.contains("fullIncognitoMode()") }

    assertWithMessage("reads of the full incognito setting in the tabs manager").that(readers).isEqualTo(1)
  }

  private fun enclosingFunction(lines: List<String>, index: Int): String =
    (index downTo 0).map { lines[it] }.firstOrNull { FUNCTION.containsMatchIn(it) }?.trim().orEmpty()

  private companion object {
    val CALL = Regex("""\bresolve\(""")
    val DEFINITION = Regex("""\bfun\s+resolve\(""")
    val FUNCTION = Regex("""^\s*(?:(?:private|override|internal|suspend)\s+)*fun\s""")
  }
}
