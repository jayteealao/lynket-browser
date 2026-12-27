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
import androidx.lifecycle.SavedStateHandle
import arun.com.chromer.shared.Constants.EXTRA_KEY_INCOGNITO
import arun.com.chromer.shared.Privacy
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
 * Writes the privacy of the link into this intent: an incognito link gets the mark, a normal one
 * gets nothing. This file is the one place that writes the mark.
 */
fun Intent.putPrivacy(privacy: Privacy): Intent = apply {
  if (privacy.isIncognito) markIncognito()
}

/**
 * Writes the privacy and says it either way: an incognito link gets the mark, a normal one the
 * extra set to false. For the intents of a tab's own actions and of a bubble launch, which said
 * "normal" in the extra before the category was written.
 */
fun Intent.putStatedPrivacy(privacy: Privacy): Intent = apply {
  if (privacy.isIncognito) markIncognito() else putExtra(EXTRA_KEY_INCOGNITO, false)
}

/**
 * Takes the mark off this intent, category and extra. For an intent a web page wrote, which must
 * not carry Lynket's own mark into another app or screen.
 */
fun Intent.dropIncognitoMark(): Intent = apply {
  removeCategory(CATEGORY_INCOGNITO)
  removeExtra(EXTRA_KEY_INCOGNITO)
}

/** The privacy of the link of this intent, read from the category or the extra. */
fun Intent.privacy(): Privacy = Privacy.of(isMarkedIncognito())

/**
 * The privacy of the screen that holds this handle. The handle holds the extras of the launch
 * intent, and not its categories, so it reads the extra.
 */
fun SavedStateHandle.privacy(): Privacy = Privacy.of(get<Boolean>(EXTRA_KEY_INCOGNITO) == true)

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

/**
 * Tasks whose Custom Tab this process started and whose provider page has not covered it yet. Such
 * a task holds only the Custom Tab activity for a moment, as a tab whose browser died does, but it
 * is alive, so the task search never takes it for dead. Injected beside [IncognitoTasks], so it
 * lives and dies with the app component, and no test inherits another test's tasks.
 */
@Singleton
class StartingTasks @Inject constructor() {
  private val taskIds = mutableSetOf<Int>()

  @Synchronized
  fun add(taskId: Int) {
    taskIds += taskId
  }

  @Synchronized
  fun remove(taskId: Int) {
    taskIds -= taskId
  }

  @Synchronized
  operator fun contains(taskId: Int): Boolean = taskId in taskIds
}
