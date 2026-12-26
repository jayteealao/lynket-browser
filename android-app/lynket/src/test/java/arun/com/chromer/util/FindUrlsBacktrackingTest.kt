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

package arun.com.chromer.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.regex.Pattern

/**
 * A link followed by a run of punctuation is found at once by a regex engine that retries every
 * way of splitting the run, as the phone's does.
 *
 * The JVM's own engine (JDK 9 and later) remembers the places where a greedy loop already failed
 * and skips them, so on the JVM even a pattern that backtracks exponentially looks fast; Android's
 * engine has no such shortcut. The JVM turns the shortcut off for a pattern with a back reference,
 * so this test adds an alternative `|\1`, which never matches (group 1 is unset there) and changes
 * no result, and runs the link pattern with every retry the phone would make.
 */
class FindUrlsBacktrackingTest {

  private fun linkPatternWithoutTheJvmShortcut(): Pattern {
    val field = Utils::class.java.getDeclaredField("WEB_LINK").apply { isAccessible = true }
    val pattern = field.get(null) as Pattern
    return Pattern.compile(pattern.pattern() + "|\\1", pattern.flags())
  }

  private fun Pattern.findAll(text: String): List<String> {
    val matcher = matcher(text)
    return buildList { while (matcher.find()) add(matcher.group()) }
  }

  // 26 characters: an exponential pattern needs seconds here and hours at 40.
  @Test(timeout = 2000)
  fun dotsAfterALinkAreHandledAtOnceWithEveryRetry() {
    val found = linkPatternWithoutTheJvmShortcut().findAll("see http://a.com/" + ".".repeat(26) + " then")
    assertThat(found).hasSize(1)
  }

  @Test(timeout = 2000)
  fun exclamationMarksAfterAWwwAddressAreHandledAtOnceWithEveryRetry() {
    val found = linkPatternWithoutTheJvmShortcut().findAll("www.a.com/x" + "!".repeat(26) + " ")
    assertThat(found).hasSize(1)
  }
}
