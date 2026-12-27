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

package arun.com.chromer.data.webarticle

import arun.com.chromer.data.webarticle.model.WebArticle
import arun.com.chromer.util.parser.extraction.yieldsReaderBlock

/**
 * True when the reader can show this article: at least one of its elements gives a block. An
 * article without one is not stored, so Retry reads the page again.
 */
fun WebArticle.hasReaderBlocks(): Boolean = elements?.any { it.yieldsReaderBlock() } == true
