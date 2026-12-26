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

package arun.com.chromer.tabs

import android.app.Application
import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import arun.com.chromer.shared.Constants.EXTRA_KEY_INCOGNITO
import arun.com.chromer.shared.Privacy
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The one reader and writer of the incognito mark. A request made before the update carries only
 * the extra, and must still read incognito.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class IncognitoMarkTest {

  @Test
  fun aRequestMadeBeforeTheUpdateWithOnlyTheExtraReadsIncognito() {
    val old = Intent(Intent.ACTION_VIEW).putExtra(EXTRA_KEY_INCOGNITO, true)

    assertThat(old.privacy()).isEqualTo(Privacy.Incognito)
  }

  @Test
  fun anIntentWithOnlyTheCategoryReadsIncognito() {
    val intent = Intent(Intent.ACTION_VIEW).addCategory(CATEGORY_INCOGNITO)

    assertThat(intent.privacy()).isEqualTo(Privacy.Incognito)
  }

  @Test
  fun anIntentWithNoMarkReadsNormal() {
    assertThat(Intent(Intent.ACTION_VIEW).privacy()).isEqualTo(Privacy.Normal)
  }

  @Test
  fun anIncognitoPrivacyWritesTheCategoryAndTheExtra() {
    val intent = Intent(Intent.ACTION_VIEW).putPrivacy(Privacy.Incognito)

    assertThat(intent.hasCategory(CATEGORY_INCOGNITO)).isTrue()
    assertThat(intent.getBooleanExtra(EXTRA_KEY_INCOGNITO, false)).isTrue()
  }

  @Test
  fun aNormalPrivacyWritesNeither() {
    val intent = Intent(Intent.ACTION_VIEW).putPrivacy(Privacy.Normal)

    assertThat(intent.categories).isNull()
    assertThat(intent.hasExtra(EXTRA_KEY_INCOGNITO)).isFalse()
  }

  @Test
  fun aStatedPrivacyWritesTheMarkOrANormalExtra() {
    val incognito = Intent(Intent.ACTION_VIEW).putStatedPrivacy(Privacy.Incognito)
    assertThat(incognito.hasCategory(CATEGORY_INCOGNITO)).isTrue()
    assertThat(incognito.privacy()).isEqualTo(Privacy.Incognito)

    val normal = Intent(Intent.ACTION_VIEW).putStatedPrivacy(Privacy.Normal)
    assertThat(normal.categories).isNull()
    assertThat(normal.getBooleanExtra(EXTRA_KEY_INCOGNITO, true)).isFalse()
    assertThat(normal.privacy()).isEqualTo(Privacy.Normal)
  }

  @Test
  fun aSavedStateWithTheExtraReadsIncognito() {
    assertThat(SavedStateHandle(mapOf(EXTRA_KEY_INCOGNITO to true)).privacy()).isEqualTo(Privacy.Incognito)
  }

  @Test
  fun anEmptySavedStateReadsNormal() {
    assertThat(SavedStateHandle().privacy()).isEqualTo(Privacy.Normal)
  }
}
