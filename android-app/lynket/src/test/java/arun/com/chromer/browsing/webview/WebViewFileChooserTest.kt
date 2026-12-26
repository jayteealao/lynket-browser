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

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import arun.com.chromer.R
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** A file field opens a picker; the pick, and also a cancel, answers the page exactly once. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class WebViewFileChooserTest {
  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  private val application: Application get() = RuntimeEnvironment.getApplication()

  @Before
  fun setUp() {
    hiltRule.inject()
  }

  private fun open(): WebViewActivity {
    val intent = Intent(application, WebViewActivity::class.java).setData(Uri.parse("https://example.com/form"))
    return Robolectric.buildActivity(WebViewActivity::class.java, intent).setup().get()
  }

  private fun WebViewActivity.ownWebView(): WebView =
    WebViewActivity::class.java.getDeclaredField("webView").apply { isAccessible = true }.get(this) as WebView

  private val fileParams = object : WebChromeClient.FileChooserParams() {
    override fun getMode() = MODE_OPEN
    override fun getAcceptTypes() = arrayOf("*/*")
    override fun isCaptureEnabled() = false
    override fun getTitle(): CharSequence? = null
    override fun getFilenameHint(): String? = null
    override fun createIntent() = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
  }

  /** Records each answer the page gets. */
  private class Answers : ValueCallback<Array<Uri>?> {
    val got = mutableListOf<List<Uri>?>()
    override fun onReceiveValue(value: Array<Uri>?) {
      got += value?.toList()
    }
  }

  private fun WebViewActivity.chooseFile(answers: Answers): Boolean {
    val view = ownWebView()
    return shadowOf(view).webChromeClient.onShowFileChooser(view, answers, fileParams)
  }

  @Test
  fun aFileFieldOpensThePickerAndThePickAnswersThePage() {
    val activity = open()
    val answers = Answers()

    assertThat(activity.chooseFile(answers)).isTrue()
    val started = shadowOf(activity).nextStartedActivityForResult
    assertThat(started.intent.action).isEqualTo(Intent.ACTION_GET_CONTENT)

    val picked = Uri.parse("content://files/1")
    shadowOf(activity).receiveResult(started.intent, Activity.RESULT_OK, Intent().setData(picked))

    assertThat(answers.got).containsExactly(listOf(picked))
  }

  @Test
  fun aCancelAnswersThePageWithNothing() {
    val activity = open()
    val answers = Answers()
    activity.chooseFile(answers)
    val started = shadowOf(activity).nextStartedActivityForResult

    shadowOf(activity).receiveResult(started.intent, Activity.RESULT_CANCELED, null)

    assertThat(answers.got).containsExactly(null)
  }

  @Test
  fun aSecondFieldBeforeAPickAnswersTheFirstWithNothing() {
    val activity = open()
    val first = Answers()
    val second = Answers()
    activity.chooseFile(first)
    activity.chooseFile(second)
    val started = shadowOf(activity).nextStartedActivityForResult

    val picked = Uri.parse("content://files/2")
    shadowOf(activity).receiveResult(started.intent, Activity.RESULT_OK, Intent().setData(picked))

    assertThat(first.got).containsExactly(null)
    assertThat(second.got).containsExactly(listOf(picked))
  }

  @Test
  fun withNoPickerThePageGetsNothingAndAMessage() {
    val activity = open()
    shadowOf(application).checkActivities(true)
    val answers = Answers()

    assertThat(activity.chooseFile(answers)).isTrue()

    assertThat(answers.got).containsExactly(null)
    assertThat(ShadowToast.getTextOfLatestToast()).isEqualTo(application.getString(R.string.web_view_no_file_picker))
  }

  @Test
  fun onlyOtherAppsContentReachesThePage() {
    val activity = open()
    fun answer(result: Intent): List<Uri>? {
      val answers = Answers()
      activity.chooseFile(answers)
      val started = shadowOf(activity).nextStartedActivityForResult
      shadowOf(activity).receiveResult(started.intent, Activity.RESULT_OK, result)
      return answers.got.single()
    }
    val own = Uri.parse("content://${application.packageName}.fileprovider/private/a")
    val other = Uri.parse("content://com.example.files/b")

    assertThat(answer(Intent().setData(Uri.parse("file:///data/data/${application.packageName}/files/x")))).isNull()
    assertThat(answer(Intent().setData(own))).isNull()
    assertThat(answer(Intent().setData(Uri.parse("content://0@${application.packageName}.fileprovider/private/a")))).isNull()
    val mixed = Intent().apply {
      clipData = ClipData.newRawUri("", Uri.parse("file:///sdcard/c")).apply {
        addItem(ClipData.Item(own))
        addItem(ClipData.Item(other))
      }
    }
    assertThat(answer(mixed)).containsExactly(other)
  }

  /** Older WebViews give a field's extension as the picker's type, which no app takes. */
  @Test
  fun theSecondPickerTakesAnyFileWithTheFieldsTypesAndSeveralWhenAsked() {
    fun params(types: Array<String>, mode: Int) = object : WebChromeClient.FileChooserParams() {
      override fun getMode() = mode
      override fun getAcceptTypes() = types
      override fun isCaptureEnabled() = false
      override fun getTitle(): CharSequence? = null
      override fun getFilenameHint(): String? = null
      override fun createIntent() = Intent(Intent.ACTION_GET_CONTENT).setType(types.firstOrNull())
    }
    android.webkit.MimeTypeMap.getSingleton().let { org.robolectric.Shadows.shadowOf(it).addExtensionMimeTypeMapping("pdf", "application/pdf") }

    val pdf = genericPicker(params(arrayOf(".pdf"), WebChromeClient.FileChooserParams.MODE_OPEN))
    assertThat(pdf.type).isEqualTo("*/*")
    assertThat(pdf.categories).contains(Intent.CATEGORY_OPENABLE)
    assertThat(pdf.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)).asList().containsExactly("application/pdf")
    assertThat(pdf.hasExtra(Intent.EXTRA_ALLOW_MULTIPLE)).isFalse()

    // An entry no type names (an unknown extension, a bare word) leaves the picker open to any file.
    assertThat(genericPicker(params(arrayOf(".pdf,.abc"), WebChromeClient.FileChooserParams.MODE_OPEN)).hasExtra(Intent.EXTRA_MIME_TYPES)).isFalse()
    assertThat(genericPicker(params(arrayOf(".pdf", "pdf"), WebChromeClient.FileChooserParams.MODE_OPEN)).hasExtra(Intent.EXTRA_MIME_TYPES)).isFalse()

    val many = genericPicker(params(arrayOf(""), WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE))
    assertThat(many.hasExtra(Intent.EXTRA_MIME_TYPES)).isFalse()
    assertThat(many.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)).isTrue()
  }

  /**
   * A field with accept=".pdf" on an older WebView: its own picker has the type ".pdf", which a
   * picker that names real types does not take, so the field opens the picker for any file that
   * offers PDF files.
   */
  @Test
  fun aFieldWhosePickerNoAppTakesOpensThePickerForAnyFile() {
    android.webkit.MimeTypeMap.getSingleton().let { shadowOf(it).addExtensionMimeTypeMapping("pdf", "application/pdf") }
    // A picker app that names a real type, as document pickers do, not "*/*".
    val picker = android.content.ComponentName("com.example.files", "com.example.files.Picker")
    shadowOf(application.packageManager).apply {
      addActivityIfNotPresent(picker)
      addIntentFilterForActivity(
        picker,
        android.content.IntentFilter(Intent.ACTION_GET_CONTENT).apply {
          addCategory(Intent.CATEGORY_DEFAULT)
          addCategory(Intent.CATEGORY_OPENABLE)
          addDataType("application/pdf")
        },
      )
    }
    val pdfField = object : WebChromeClient.FileChooserParams() {
      override fun getMode() = MODE_OPEN
      override fun getAcceptTypes() = arrayOf(".pdf")
      override fun isCaptureEnabled() = false
      override fun getTitle(): CharSequence? = null
      override fun getFilenameHint(): String? = null
      override fun createIntent() = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(".pdf")
    }
    val activity = open()
    assertThat(pdfField.createIntent().resolveActivity(application.packageManager)).isNull()

    val view = activity.ownWebView()
    assertThat(shadowOf(view).webChromeClient.onShowFileChooser(view, Answers(), pdfField)).isTrue()

    val started = shadowOf(activity).nextStartedActivityForResult.intent
    assertThat(started.type).isEqualTo("*/*")
    assertThat(started.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)).asList().containsExactly("application/pdf")
    assertThat(started.resolveActivity(application.packageManager)).isEqualTo(picker)
  }
}
