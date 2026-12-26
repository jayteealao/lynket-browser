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


package arun.com.chromer.shared

/**
 * Whether a link is private. Every call that opens or stores a link takes one, with no default, so
 * the compiler refuses a call that forgets to say it.
 */
enum class Privacy {
  Normal,
  Incognito;

  val isIncognito: Boolean get() = this == Incognito

  companion object {
    fun of(incognito: Boolean): Privacy = if (incognito) Incognito else Normal
  }
}
