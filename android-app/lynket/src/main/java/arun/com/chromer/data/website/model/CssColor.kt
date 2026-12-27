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

package arun.com.chromer.data.website.model

import android.graphics.Color
import androidx.annotation.ColorInt
import arun.com.chromer.shared.Constants.NO_COLOR

/**
 * Reads a page's `theme-color` as CSS writes colours: `#rgb`, `#rgba`, `#rrggbb`, `#rrggbbaa`,
 * `rgb()` and `rgba()` (with commas or spaces, numbers or percentages) and colour names. The
 * result is the solid colour (a partly transparent one loses its transparency), or [NO_COLOR] for
 * a value that is not a colour or is fully transparent, which no bar can show.
 */
object CssColor {

  /**
   * Opaque white is the same number as [NO_COLOR], so a white page colour is given one step off
   * white in blue, which looks the same, and is not taken for "no colour".
   */
  @ColorInt
  const val WHITE: Int = 0xFFFFFFFE.toInt()

  private val HEX = Regex("#([0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})")
  private val RGB = Regex("rgba?\\((.*)\\)", RegexOption.IGNORE_CASE)
  private val NAME = Regex("[a-zA-Z]+")
  private val SEPARATORS = Regex("[\\s,/]+")

  @ColorInt
  fun parse(value: String?): Int {
    val css = value?.trim() ?: return NO_COLOR
    val argb = HEX.matchEntire(css)?.let { hex(it.groupValues[1]) }
      ?: RGB.matchEntire(css)?.let { rgb(it.groupValues[1]) }
      ?: if (NAME.matches(css)) named(css) else null
    if (argb == null || argb ushr 24 == 0) return NO_COLOR
    val solid = argb or 0xFF000000.toInt()
    return if (solid == NO_COLOR) WHITE else solid
  }

  private fun hex(digits: String): Int {
    // #rgb and #rgba repeat each digit; the alpha comes last in CSS.
    val full = if (digits.length <= 4) digits.map { "$it$it" }.joinToString("") else digits
    val rgb = full.substring(0, 6).toInt(16)
    val alpha = if (full.length == 8) full.substring(6, 8).toInt(16) else 0xFF
    return (alpha shl 24) or rgb
  }

  private fun rgb(arguments: String): Int? {
    val parts = arguments.trim().split(SEPARATORS)
    if (parts.size != 3 && parts.size != 4) return null
    val (red, green, blue) = parts.take(3).map { channel(it) ?: return null }
    val alpha = if (parts.size == 4) alpha(parts[3]) ?: return null else 0xFF
    return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
  }

  /** A channel of `rgb()`: 0 to 255, or a percentage of 255. */
  private fun channel(part: String): Int? {
    val number = if (part.endsWith('%')) part.dropLast(1).toFloatOrNull()?.times(2.55f) else part.toFloatOrNull()
    return number?.let { Math.round(it.coerceIn(0f, 255f)) }
  }

  /** The alpha of `rgba()`: 0 to 1, or a percentage. */
  private fun alpha(part: String): Int? {
    val number = if (part.endsWith('%')) part.dropLast(1).toFloatOrNull()?.div(100f) else part.toFloatOrNull()
    return number?.let { Math.round(it.coerceIn(0f, 1f) * 255f) }
  }

  /** CSS names whose value differs from the one Android's colour parser gives them. */
  private val CSS_NAMES = mapOf(
    "green" to 0xFF008000.toInt(),
    "gray" to 0xFF808080.toInt(),
    "grey" to 0xFF808080.toInt(),
    "darkgray" to 0xFFA9A9A9.toInt(),
    "darkgrey" to 0xFFA9A9A9.toInt(),
    "lightgray" to 0xFFD3D3D3.toInt(),
    "lightgrey" to 0xFFD3D3D3.toInt(),
  )

  private fun named(name: String): Int? {
    if (name.equals("transparent", ignoreCase = true)) return 0
    CSS_NAMES[name.lowercase()]?.let { return it }
    return try {
      Color.parseColor(name)
    } catch (e: IllegalArgumentException) {
      null
    }
  }
}
