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

package arun.com.chromer.browsing.backgroundloading

import arun.com.chromer.shared.Privacy

interface BackgroundLoadingStrategy {

  /**
   * Prepares [url] in the background; an incognito link is never read ahead into a store. Returns
   * the mark that the tab started for it must carry, or null when no tab is needed.
   */
  fun prepare(url: String, privacy: Privacy): String?

  /** Forgets the preparation of [token], when its tab did not start. */
  fun cancel(token: String) {}
}
