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

import android.content.Intent
import android.os.Looper
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController

/**
 * The web head services a test case started, so that the case can end them all.
 *
 * A living service keeps waits of its motion scope, which runs on Compose's one main-thread
 * dispatcher for the whole test JVM. That dispatcher posts to the main looper only when its flag
 * says nothing is posted yet. Robolectric clears the looper between cases: a wait that ends and
 * posts just before that clear leaves the flag set with no message behind it, and from then on
 * nothing on that dispatcher runs, in this class or the next. [endAll] destroys each service, which
 * cancels its motion scope and its waits, and then idles the looper, which runs anything already
 * posted and so clears the flag.
 */
class RunningWebHeadServices {
  private val running = mutableListOf<ServiceController<WebHeadService>>()

  /** Notes [controller] as running, and returns it. */
  fun track(controller: ServiceController<WebHeadService>): ServiceController<WebHeadService> {
    running += controller
    return controller
  }

  /** Builds a service, with [intent] when given, and notes it as running. */
  fun build(intent: Intent? = null): ServiceController<WebHeadService> = track(
    if (intent == null) {
      Robolectric.buildService(WebHeadService::class.java)
    } else {
      Robolectric.buildService(WebHeadService::class.java, intent)
    },
  )

  /** Destroys [controller], as a case that ends its service itself does. */
  fun destroy(controller: ServiceController<WebHeadService>) {
    running -= controller
    controller.destroy()
  }

  /** Destroys every service still running, then idles the main looper. Call it from an `@After`. */
  fun endAll() {
    running.toList().forEach(::destroy)
    shadowOf(Looper.getMainLooper()).idle()
  }
}
