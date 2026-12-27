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

package arun.com.chromer.util.parser.extraction

import org.jsoup.nodes.Element

/**
 * True when the reader shows this element as at least one block: it has text by the legacy rule,
 * is not an image, and a list has an item with text. The reader's block list and the stores'
 * test for a readable article both use it, so they agree, and the test stops at the first block.
 */
fun Element.yieldsReaderBlock(): Boolean {
  if (legacyText().isBlank()) return false
  return when (tagName().lowercase()) {
    "img" -> false
    "ul", "ol" -> children().any { it.isReaderListItem() }
    else -> true
  }
}

/** True for a `li` with text by the legacy rule. */
fun Element.isReaderListItem(): Boolean = tagName().equals("li", true) && legacyText().isNotBlank()
