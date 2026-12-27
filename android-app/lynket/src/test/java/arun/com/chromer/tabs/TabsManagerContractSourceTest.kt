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
 * The contract to bring a tab forward or close it is the pair that takes a tab with its task
 * ([TabsManager.reOrderTab], [TabsManager.finishTab]). The by-address search finds the first task of
 * an address, which is the wrong one when two tabs share it, so it stays inside the implementation
 * as the fallback for a tab that has no task.
 */
class TabsManagerContractSourceTest {

  private val tabs = File("src/main/java/arun/com/chromer/tabs")

  @Test
  fun theInterfaceOffersNoByAddressPair() {
    val text = File(tabs, "TabsManager.kt").readText()

    assertWithMessage("by-address functions of the interface").that(BY_ADDRESS.findAll(text).map { it.value }.toList()).isEmpty()
    assertThat(text).contains("fun reOrderTab(")
    assertThat(text).contains("fun finishTab(")
  }

  @Test
  fun theImplementationKeepsTheByAddressPairPrivate() {
    val text = File(tabs, "DefaultTabsManager.kt").readText()

    val declared = Regex("""(?m)^\s*(.*)fun (?:reOrderTabByUrl|finishTabByUrl)\(""").findAll(text).map { it.groupValues[1] }.toList()

    assertThat(declared).hasSize(2)
    assertWithMessage("modifiers of the by-address functions").that(declared.all { it.contains("private") && !it.contains("override") }).isTrue()
  }

  private companion object {
    val BY_ADDRESS = Regex("""fun (?:reOrderTabByUrl|finishTabByUrl)\(""")
  }
}
