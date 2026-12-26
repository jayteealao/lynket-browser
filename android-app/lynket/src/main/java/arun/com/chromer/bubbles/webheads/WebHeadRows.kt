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

package arun.com.chromer.bubbles.webheads

import arun.com.chromer.data.website.model.Website
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** One open web head as the web head list shows it: its site, and how its page opens. */
data class WebHeadRow(val website: Website, val incognito: Boolean, val fromAmp: Boolean)

/**
 * The open web heads, newest first, as the web head service publishes them after every change. The
 * web head list reads them, so a list built again (a rotation, a return after process death) shows
 * only the heads that are open, and closes when none is left.
 */
@Singleton
class WebHeadRows @Inject constructor() {
  val rows: StateFlow<List<WebHeadRow>>
    field = MutableStateFlow(emptyList())

  fun publish(rows: List<WebHeadRow>) {
    this.rows.value = rows
  }
}
