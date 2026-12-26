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

package arun.com.chromer.browsing.webview

import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * A page's fullscreen view, such as a video, over the whole window with the system bars hidden.
 * Back, the page or [hide] leaves it, and the page is told once.
 */
class PageFullscreen(private val activity: ComponentActivity) {
  private var view: View? = null
  private var callback: WebChromeClient.CustomViewCallback? = null

  private val backCallback = object : OnBackPressedCallback(false) {
    override fun handleOnBackPressed() = hide()
  }

  init {
    activity.onBackPressedDispatcher.addCallback(activity, backCallback)
  }

  val isShowing: Boolean get() = view != null

  fun show(custom: View, onHidden: WebChromeClient.CustomViewCallback) {
    if (view != null) {
      // One fullscreen view at a time: the new one is turned down.
      onHidden.onCustomViewHidden()
      return
    }
    view = custom
    callback = onHidden
    custom.setBackgroundColor(Color.BLACK)
    (custom.parent as? ViewGroup)?.removeView(custom)
    (activity.window.decorView as ViewGroup).addView(
      custom,
      FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
    )
    WindowCompat.getInsetsController(activity.window, custom).apply {
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      hide(WindowInsetsCompat.Type.systemBars())
    }
    backCallback.isEnabled = true
  }

  fun hide() {
    val custom = view ?: return
    view = null
    backCallback.isEnabled = false
    (custom.parent as? ViewGroup)?.removeView(custom)
    WindowCompat.getInsetsController(activity.window, activity.window.decorView).show(WindowInsetsCompat.Type.systemBars())
    callback?.also { callback = null }?.onCustomViewHidden()
  }
}
