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

package arun.com.chromer.bubbles

import android.content.Context
import androidx.annotation.ColorInt
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Constants
import arun.com.chromer.shared.Privacy

/** Shows a link as a floating bubble; returns false when it could not, so the caller opens a tab. */
interface FloatingBubble {

  /**
   * [color] tints the bubble's notification; [siteColor] is the site's own colour for the bars of its
   * page, or none. Pass both by name: they are colour ints with the same "none" value. Only a native
   * bubble uses [siteColor]; a web head's page finds its colour when it opens.
   */
  fun openBubble(
    website: Website,
    fromMinimize: Boolean,
    fromAmp: Boolean,
    privacy: Privacy,
    context: Context? = null,
    @ColorInt
    color: Int = Constants.NO_COLOR,
    @ColorInt
    siteColor: Int = Constants.NO_COLOR
  ): Boolean
}
