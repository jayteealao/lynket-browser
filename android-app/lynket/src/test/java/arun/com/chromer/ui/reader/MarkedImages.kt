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

package arun.com.chromer.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.SuccessResult

/**
 * A picture whose parts can be told apart on screen: white, a green square filling its top-left
 * quarter, a red band over its top 5 % and a blue band over its bottom 5 %.
 */
internal fun markedBitmap(width: Int, height: Int): Bitmap {
  val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
  val canvas = Canvas(bitmap)
  val paint = Paint()
  canvas.drawColor(Color.WHITE)
  paint.color = Color.GREEN
  canvas.drawRect(0f, 0f, width / 2f, height / 2f, paint)
  paint.color = Color.RED
  canvas.drawRect(0f, 0f, width.toFloat(), height * 0.05f, paint)
  paint.color = Color.BLUE
  canvas.drawRect(0f, height * 0.95f, width.toFloat(), height.toFloat(), paint)
  return bitmap
}

/** Every image request of the app gets a [markedBitmap] of [width] by [height] px at once. Undo with [resetMarkedImage]. */
@OptIn(DelicateCoilApi::class)
internal fun installMarkedImage(context: Context, width: Int, height: Int) {
  val image = markedBitmap(width, height).asImage()
  SingletonImageLoader.setUnsafe(
    ImageLoader.Builder(context)
      .components { add(Interceptor { chain -> SuccessResult(image, chain.request, DataSource.MEMORY) }) }
      .build()
  )
}

internal fun resetMarkedImage() = SingletonImageLoader.reset()
