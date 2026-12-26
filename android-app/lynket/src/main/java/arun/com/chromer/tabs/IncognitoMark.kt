/*
 *
 *  Lynket
 *
 *  Copyright (C) 2022 Arunkumar
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package arun.com.chromer.tabs

import android.content.Intent
import arun.com.chromer.shared.Constants.EXTRA_KEY_INCOGNITO
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The category that marks the intent of an incognito page. Android keeps the categories of a task's
 * intent in Recents after a reboot, and drops its extras, so the category is what still says that a
 * restored task is incognito. An explicit intent starts by its component, so the category takes no
 * part in finding the activity.
 */
const val CATEGORY_INCOGNITO = "arun.com.chromer.category.INCOGNITO"

/** Marks this intent as the one of an incognito page: the category, and the extra beside it. */
fun Intent.markIncognito(): Intent = apply {
  addCategory(CATEGORY_INCOGNITO)
  putExtra(EXTRA_KEY_INCOGNITO, true)
}

/**
 * Whether this intent is the one of an incognito page: it has the category, or the extra (intents,
 * tasks and pending intents made before the category was written carry only the extra).
 */
fun Intent.isMarkedIncognito(): Boolean =
  hasCategory(CATEGORY_INCOGNITO) || getBooleanExtra(EXTRA_KEY_INCOGNITO, false)

/**
 * The tasks of pages that are incognito although their intent has no mark: full incognito was on
 * when the page opened from a request made without it (a shortcut or a bubble made earlier). The
 * task search reads them as incognito, so turning the setting off does not make such a page a
 * normal tab that a normal link could bring back.
 *
 * sdlc-debt: kept in memory, so it is empty after the process dies or the phone restarts; until the page is rebuilt (which adds its task again) the task search reads that task as normal. A durable fix starts such a page again with the mark.
 */
@Singleton
class IncognitoTasks @Inject constructor() {
  private val taskIds = mutableSetOf<Int>()

  @Synchronized
  fun add(taskId: Int) {
    taskIds += taskId
  }

  @Synchronized
  operator fun contains(taskId: Int): Boolean = taskId in taskIds
}
