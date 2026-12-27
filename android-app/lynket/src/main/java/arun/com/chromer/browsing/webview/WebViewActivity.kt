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

package arun.com.chromer.browsing.webview

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.pm.PackageManager
import android.webkit.CookieManager
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import arun.com.chromer.di.hilt.ApplicationScope
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.graphics.Bitmap
import android.net.http.SslError
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import arun.com.chromer.R
import arun.com.chromer.browsing.BrowsingActivity
import arun.com.chromer.browsing.menu.MenuDelegate
import arun.com.chromer.bubbles.BubblePageCount
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.shared.Constants
import arun.com.chromer.util.WebUrl
import arun.com.chromer.ui.theme.ChromerThemeFromSettings
import arun.com.chromer.ui.webview.PageLoad
import arun.com.chromer.ui.webview.WebViewBarsState
import arun.com.chromer.ui.webview.siteOf
import arun.com.chromer.ui.webview.WebViewPage
import arun.com.chromer.ui.webview.WebViewScreen
import arun.com.chromer.util.ColorUtil
import arun.com.chromer.util.network.NetworkMonitor
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber
import javax.inject.Inject

/**
 * The built-in web view. It keeps its class name and manifest entry (tab detection and native
 * Bubbles, through [EmbeddableWebViewActivity], start it by name). The WebView is a View created
 * once per activity and shown inside the Compose screen through an AndroidView, wrapped by a
 * SwipeRefreshLayout for pull to refresh. The manifest handles rotation, fold and bubble resize
 * itself, so the page and its history stay; saveState covers process death.
 */
@AndroidEntryPoint
open class WebViewActivity : BrowsingActivity() {
  @Inject
  lateinit var menuDelegate: MenuDelegate

  @Inject
  lateinit var networkMonitor: NetworkMonitor

  @Inject
  lateinit var incognitoWebProfile: IncognitoWebProfile

  @Inject
  lateinit var downloadHostCheck: DownloadHostCheck

  @Inject
  @ApplicationScope
  lateinit var appScope: CoroutineScope

  private var webView: WebView? = null
  private var swipeRefresh: SwipeRefreshLayout? = null
  private val bars = WebViewBarsState()
  private var page by mutableStateOf(WebViewPage(title = "", address = "", progress = 0))
  /** Whether the person dismissed the shared cookies notice on this page. */
  private var noticeDismissed by mutableStateOf(false)
  /** The bar's colour now: the site's once its details load. */
  protected var toolbarColour by mutableIntStateOf(0)
    private set

  // The address the page itself is loading, after redirects. A certificate error at any other
  // address belongs to an image, a script or a frame, and leaves the page as it is.
  private var mainFrameAddress = ""

  /** Whether this incognito page could not get its profile, so it shows the failed state. */
  private var profileFailed = false

  /** Follows the page from its load start to loaded or failed, for both the tab and the bubble. */
  private val loadTracker by lazy {
    PageLoadTracker(isOnline = { networkMonitor.isOnlineNow() }, onChange = {
      // A failed page is titled with its site, as the WebView's own error page has no real title.
      page = page.copy(load = it, title = if (it is PageLoad.Failed && !it.retrying) siteOf(it.address) else page.title)
    })
  }

  /** Whether the page failed and no retry runs, so what the WebView shows is its own error page. */
  private val showsFailure: Boolean
    get() = (loadTracker.state as? PageLoad.Failed)?.retrying == false

  // Retry loads the address that failed again, so the WebView's own error page is never reloaded.
  private fun retryFailedPage() {
    if (profileFailed) {
      // The page never had its incognito profile: it starts anew, which tries the profile again.
      recreate()
      return
    }
    val address = loadTracker.retry() ?: return
    page = page.copy(progress = 0)
    mainFrameAddress = address
    webView?.loadUrl(address)
  }

  // Back goes through the page history first; with predictive back (targetSdk 36) the system no
  // longer calls onBackPressed, so the callback is enabled only while the page can go back.
  private val webBackCallback = object : OnBackPressedCallback(false) {
    override fun handleOnBackPressed() {
      webView?.goBack()
    }
  }

  /**
   * Downloads that wait for storage access (Android 7 to 9), asked for once for all of them. They
   * are kept across a recreation without their cookies.
   */
  private val pendingDownloads = mutableListOf<PageDownload>()

  private val storagePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    if (pendingDownloads.isEmpty()) return@registerForActivityResult
    val downloads = pendingDownloads.toList()
    pendingDownloads.clear()
    if (granted) {
      downloads.forEach(::enqueue)
    } else {
      Toast.makeText(this, R.string.web_view_download_needs_storage, Toast.LENGTH_SHORT).show()
    }
  }

  /** The page's fullscreen view, such as a video. */
  private var fullscreen: PageFullscreen? = null

  /** The page's file field that waits for a pick; it is answered exactly once. */
  private var pendingFileCallback: ValueCallback<Array<Uri>>? = null

  private val fileChooserLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    answerFileChooser(pickedFiles(result.resultCode, result.data, packageName))
  }

  /** Starts the first picker an app takes; an ActivityNotFoundException is left to the caller. */
  private fun launchFirst(pickers: List<Intent>) {
    fileChooserLauncher.launch(pickers.firstOrNull { it.resolveActivity(packageManager) != null } ?: pickers.last())
  }

  private fun answerFileChooser(files: Array<Uri>?) {
    val callback = pendingFileCallback ?: return
    pendingFileCallback = null
    callback.onReceiveValue(files)
  }

  /** The WebView runs JavaScript, so it loads web links only (no javascript:, file:, content:). */
  override fun acceptsLink(url: String): Boolean = WebUrl.hasWebScheme(url)

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    // BrowsingActivity already closed: with a message for a missing link, silently for a refused one.
    val url = intent?.dataString?.takeUnless { isFinishing } ?: return
    toolbarColour = intent.getIntExtra(Constants.EXTRA_KEY_TOOLBAR_COLOR, ContextCompat.getColor(this, R.color.colorPrimary))
    page = page.copy(title = website?.safeLabel() ?: url, address = url)

    val view = try {
      WebView(this)
    } catch (e: Exception) {
      // The WebView package is missing or disabled.
      Timber.e(e)
      Toast.makeText(this, R.string.web_view_not_found, Toast.LENGTH_LONG).show()
      finish()
      return
    }
    Timber.d("WebView created")
    webView = view
    incognitoWebProfile.webViewMade()
    // An incognito page takes its profile before any other use of its WebView; it may load later,
    // once the profile is ready.
    var profileReady = !incognito
    var setUp = false
    val savedPage = savedInstanceState?.getBundle(KEY_WEB_VIEW_STATE)
    val load = load@{
      if (webView !== view || isDestroyed) return@load
      val restored = savedPage?.let { view.restoreState(it) } != null
      mainFrameAddress = url
      if (!restored) view.loadUrl(url)
    }
    if (incognito) {
      incognitoWebProfile.attach(view, onReady = {
        profileReady = true
        if (setUp) load()
      }, onFailed = {
        profileFailed = true
        loadTracker.started(url)
        loadTracker.mainFrameError(WebViewClient.ERROR_UNKNOWN, url)
      })
    }
    hideFromScreenShareWhenIncognito(view)
    setupWebView(view)
    setUp = true
    mainFrameAddress = url
    if (profileReady) load()
    onBackPressedDispatcher.addCallback(this, webBackCallback)
    // Added after the page's own Back, so Back leaves fullscreen first.
    fullscreen = PageFullscreen(this)

    noticeDismissed = savedInstanceState?.getBoolean(KEY_NOTICE_DISMISSED) == true
    savedInstanceState?.getStringArrayList(KEY_PENDING_DOWNLOADS)?.chunked(4)?.forEach { (address, agent, disposition, type) ->
      pendingDownloads += PageDownload(address, agent.ifEmpty { null }, disposition.ifEmpty { null }, type.ifEmpty { null }, cookies = null)
    }
    // Without separate profiles, an incognito page shares cookies with normal pages: it says so.
    val sharedCookiesNotice = getString(R.string.web_view_incognito_shared_cookies)
      .takeIf { incognito && !incognitoWebProfile.supported }
    val menuItems = menuDelegate.menuItems()
    val bottomBarItems = menuDelegate.bottomBarItems()
    setContent {
      ChromerThemeFromSettings(applySystemBars = false) {
        WebViewScreen(
          page = page,
          toolbarColour = Color(toolbarColour),
          menuItems = menuItems,
          bottomBarItems = bottomBarItems,
          bars = bars,
          onClose = ::finish,
          onMenuItem = { menuDelegate.handleItemSelected(it.id) },
          onRetry = ::retryFailedPage,
          notice = sharedCookiesNotice?.takeUnless { noticeDismissed },
          onDismissNotice = { noticeDismissed = true },
          modifier = Modifier.semantics { testTagsAsResourceId = true },
        ) { modifier ->
          AndroidView(
            factory = { context ->
              SwipeRefreshLayout(context).apply {
                (view.parent as? ViewGroup)?.removeView(view)
                addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                setOnRefreshListener { view.reload() }
                setColorSchemeColors(toolbarColour, ColorUtil.getClosestAccentColor(toolbarColour))
                swipeRefresh = this
              }
            },
            onRelease = { layout ->
              layout.removeAllViews()
              swipeRefresh = null
            },
            modifier = modifier,
          )
        }
      }
    }
  }

  /** On Android 15 and later, an incognito page is hidden from a screen share; normal pages are not. */
  private fun hideFromScreenShareWhenIncognito(view: WebView) {
    if (!incognito || Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
    view.contentSensitivity = View.CONTENT_SENSITIVITY_SENSITIVE
  }

  @SuppressLint("SetJavaScriptEnabled")
  private fun setupWebView(view: WebView) {
    view.webViewClient = object : WebViewClient() {
      override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        url?.let {
          mainFrameAddress = it
          page = page.copy(address = it)
          loadTracker.started(it)
          loadWebsiteDetails(it)
        }
      }

      override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        swipeRefresh?.isRefreshing = false
        loadTracker.finished(url.orEmpty())
        // A debug log line with no address; the link-open timing check reads the first one.
        Timber.d("Page finished")
      }

      // Only the page itself can fail the page: an image, a frame or a script that does not load
      // leaves the page as it is. An HTTP error, such as a site's own 404 page, is the site's page.
      override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
        super.onReceivedError(view, request, error)
        if (request?.isForMainFrame != true) return
        loadTracker.mainFrameError(error?.errorCode ?: ERROR_UNKNOWN, request.url.toString())
      }

      // A web link the page follows, or a redirect of the page, is the page's own address from now
      // on. Any other link never reaches the WebView, which cannot load it, so the page stays; it
      // opens only when the person tapped it in the page itself.
      override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        request ?: return false
        val url = request.url.toString()
        if (loadedByWebView(url)) {
          if (request.isForMainFrame) mainFrameAddress = url
          return false
        }
        if (request.isForMainFrame && request.hasGesture()) openPageLink(pageLink(url, packageName))
        return true
      }

      // A page whose certificate is not trusted never loads, and there is no way to continue past
      // it: the load is cancelled and the page fails. An image, a script or a frame with such a
      // certificate is only not loaded; the page stays.
      override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
        handler?.cancel()
        val url = error?.url ?: mainFrameAddress
        if (!sameAddress(url, mainFrameAddress)) return
        loadTracker.certificateError(url)
      }

      override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        webBackCallback.isEnabled = view?.canGoBack() == true
      }

      // The page's renderer runs in its own process, which the system may stop under memory
      // pressure. Unhandled, that ends the whole app; instead the dead WebView is released and
      // the screen starts again with the link.
      // Called on API 26 and later only.
      @RequiresApi(Build.VERSION_CODES.O)
      override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
        Timber.w("Page renderer gone (crashed: %b); reloading the page", detail?.didCrash() == true)
        if (view != null) onRendererGone(view)
        return true
      }
    }
    view.webChromeClient = object : WebChromeClient() {
      override fun onReceivedTitle(view: WebView?, title: String?) {
        super.onReceivedTitle(view, title)
        // The title of the WebView's own error page never reaches the bar.
        if (showsFailure) return
        if (!title.isNullOrEmpty()) page = page.copy(title = title)
      }

      override fun onProgressChanged(view: WebView?, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        page = page.copy(progress = newProgress)
      }

      override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        callback ?: return
        val shown = fullscreen
        if (view == null || shown == null) callback.onCustomViewHidden() else shown.show(view, callback)
      }

      override fun onHideCustomView() {
        fullscreen?.hide()
      }

      // A file field: an earlier field still waiting gets nothing, then the picker opens.
      override fun onShowFileChooser(view: WebView?, callback: ValueCallback<Array<Uri>>?, params: FileChooserParams?): Boolean {
        answerFileChooser(null)
        callback ?: return false
        pendingFileCallback = callback
        // Older WebViews put a field's extensions (accept=".pdf") into the picker's type, which no
        // app takes: the picker for any file, with the types it names, is the second try.
        val pickers = listOfNotNull(runCatching { params?.createIntent() }.getOrNull(), genericPicker(params))
        try {
          launchFirst(pickers)
        } catch (e: RuntimeException) {
          // No picker (ActivityNotFoundException), or one Lynket may not start (SecurityException).
          answerFileChooser(null)
          Toast.makeText(this@WebViewActivity, R.string.web_view_no_file_picker, Toast.LENGTH_SHORT).show()
        }
        return true
      }
    }
    view.settings.javaScriptEnabled = true
    // Sites keep their storage. An incognito page without its own profile would share it with
    // normal pages, so it has none and reads no cache.
    val sharesData = incognito && !incognitoWebProfile.supported
    view.settings.domStorageEnabled = !sharesData
    if (sharesData) view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
    view.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
      startDownload(url, userAgent, contentDisposition, mimeType)
    }
    view.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY -> bars.onPageScroll(scrollY, oldScrollY) }
  }

  /**
   * Saves a file the page offers in Downloads through the system's downloads. An incognito page
   * sends no cookie, as the system keeps a download's headers in its own list. The file, its
   * address and its notification still appear in the system's Downloads list and in the public
   * Downloads folder, also for an incognito page: a person who saves a file there keeps it.
   */
  private fun startDownload(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
    if (!downloadable(url)) {
      Toast.makeText(this, R.string.web_view_download_not_supported, Toast.LENGTH_SHORT).show()
      return
    }
    val cookies = if (incognito) null else runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
    val download = PageDownload(url, userAgent, contentDisposition, mimeType, cookies)
    val needsStorage = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
      ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
    if (needsStorage) {
      // A prompt that is open already answers for this download too.
      val asking = pendingDownloads.isNotEmpty()
      pendingDownloads += download
      if (!asking) storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
      return
    }
    enqueue(download)
  }

  /**
   * Hands [download] to the system's downloads off the main thread (the request makes the folder
   * and the system writes its list), on the app's scope, so a page that closes at once still
   * downloads. The message says whether it started.
   */
  private fun enqueue(download: PageDownload) {
    val app = applicationContext
    appScope.launch {
      val started = runCatching {
        // The cookie goes only with a request that stays on its host: the system sends a request's
        // headers again on each redirect.
        val cookies = download.cookies?.takeIf { download.hasStayingHost(it) }
        val request = with(download) { downloadRequest(url, userAgent, contentDisposition, mimeType, cookies) }!!
        app.getSystemService(DownloadManager::class.java)!!.enqueue(request)
      }.onFailure { Timber.e(it, "Download refused") }.isSuccess
      val message = if (started) {
        app.getString(R.string.web_view_download_started, with(download) { fileName(url, contentDisposition, mimeType) })
      } else {
        app.getString(R.string.web_view_download_failed)
      }
      withContext(Dispatchers.Main) { Toast.makeText(app, message, Toast.LENGTH_SHORT).show() }
    }
  }

  private fun PageDownload.hasStayingHost(cookies: String) = runCatching { downloadHostCheck.staysOnHost(url, userAgent, cookies) }.getOrDefault(false)

  /** Opens a link that is not the WebView's own: in the same page, in another app, or a message. */
  private fun openPageLink(link: PageLink) {
    when (link) {
      PageLink.Web -> Unit
      is PageLink.LoadHere -> loadInPage(link.url)
      is PageLink.OtherApp -> try {
        startActivity(link.intent)
      } catch (e: ActivityNotFoundException) {
        link.fallbackUrl?.let(::loadInPage) ?: noAppForLink()
      } catch (e: RuntimeException) {
        // A SecurityException or a FileUriExposedException: the link is not for us to open.
        Timber.w("App link refused: %s", e.javaClass.simpleName)
        noAppForLink()
      }
      PageLink.Refused -> noAppForLink()
    }
  }

  private fun loadInPage(url: String) {
    mainFrameAddress = url
    webView?.loadUrl(url)
  }

  private fun noAppForLink() {
    Toast.makeText(this, R.string.web_view_no_app_for_link, Toast.LENGTH_SHORT).show()
  }

  /**
   * Releases a WebView whose renderer is gone and builds the screen again on the page the person
   * was on. A page that stops the renderer again and again is not reloaded more than
   * [MAX_RENDERER_RECOVERIES] times; then the screen closes with a message.
   */
  private fun onRendererGone(view: WebView) {
    if (webView !== view) return
    webView = null
    // The back and forward list lives in the app process, so it survives the renderer.
    stateAfterRendererGone = runCatching { Bundle().also { view.saveState(it) } }.getOrNull()
    (view.parent as? ViewGroup)?.removeView(view)
    val recoveries = intent.getIntExtra(EXTRA_RENDERER_RECOVERIES, 0)
    val rebuild = !isFinishing && !isDestroyed && recoveries < MAX_RENDERER_RECOVERIES
    // A page built again keeps the incognito session: the profile is not cleared before it attaches.
    if (incognito) incognitoWebProfile.release(view, keepSession = rebuild)
    view.destroy()
    if (isFinishing || isDestroyed) return
    if (!rebuild) {
      Toast.makeText(this, R.string.web_view_page_stopped, Toast.LENGTH_LONG).show()
      finish()
      return
    }
    intent.putExtra(EXTRA_RENDERER_RECOVERIES, recoveries + 1)
    recreate()
  }

  /** The page state saved when the renderer stopped, kept for the screen built again. */
  private var stateAfterRendererGone: Bundle? = null

  override fun getCurrentUrl(): String = webView?.url ?: super.getCurrentUrl()

  /** Shows the place of this page among the open bubbles, or nothing when [count] is null. */
  protected fun showPageCount(count: BubblePageCount?) {
    page = page.copy(count = count)
  }

  override fun onWebsiteLoaded(website: Website) {
    // Site details with no title, as for a page that did not load, keep the title the bar has: the
    // page's own, or the site of a failed page. Only a page with no title yet takes the address.
    val title = website.title?.takeIf { it.isNotEmpty() && !showsFailure } ?: page.title.ifEmpty { website.safeLabel() }
    page = page.copy(title = title, address = website.url)
  }

  override fun onToolbarColorSet(websiteThemeColor: Int) {
    super.onToolbarColorSet(websiteThemeColor)
    toolbarColour = websiteThemeColor
    swipeRefresh?.setColorSchemeColors(websiteThemeColor, ColorUtil.getClosestAccentColor(websiteThemeColor))
    // Status bar icons in the toolbar's foreground colour, as the legacy toolbar's content.
    val lightContent = ColorUtil.getForegroundWhiteOrBlack(websiteThemeColor) == AndroidColor.WHITE
    enableEdgeToEdge(
      statusBarStyle = if (lightContent) {
        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
      } else {
        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
      },
    )
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    val state = webView?.let { view -> Bundle().also { view.saveState(it) } } ?: stateAfterRendererGone
    state?.let { outState.putBundle(KEY_WEB_VIEW_STATE, it) }
    outState.putBoolean(KEY_NOTICE_DISMISSED, noticeDismissed)
    if (pendingDownloads.isNotEmpty()) {
      outState.putStringArrayList(
        KEY_PENDING_DOWNLOADS,
        ArrayList(pendingDownloads.flatMap { listOf(it.url, it.userAgent.orEmpty(), it.contentDisposition.orEmpty(), it.mimeType.orEmpty()) }),
      )
    }
  }

  override fun onDestroy() {
    answerFileChooser(null)
    fullscreen?.hide()
    webView?.let { view ->
      (view.parent as? ViewGroup)?.removeView(view)
      if (incognito) incognitoWebProfile.release(view)
      view.destroy()
    }
    webView = null
    super.onDestroy()
  }

  private companion object {
    const val KEY_WEB_VIEW_STATE = "web_view_state"
    const val KEY_NOTICE_DISMISSED = "web_view_notice_dismissed"
    const val KEY_PENDING_DOWNLOADS = "web_view_pending_downloads"
    const val EXTRA_RENDERER_RECOVERIES = "arun.com.chromer.extra.RENDERER_RECOVERIES"
    const val MAX_RENDERER_RECOVERIES = 2
  }
}

/**
 * Whether [a] and [b] name the same page: the fragment does not count, and an address with no path
 * is the same as the one with the root path ("https://site" and "https://site/").
 */
internal fun sameAddress(a: String, b: String): Boolean {
  fun normal(address: String): String {
    val noFragment = address.substringBefore('#')
    val afterScheme = noFragment.indexOf("://").takeIf { it >= 0 }?.plus(3) ?: return noFragment
    return if (noFragment.indexOf('/', afterScheme) < 0) "$noFragment/" else noFragment
  }
  return normal(a) == normal(b)
}

/**
 * The files a picker returned, or null for a cancel: one address, or several from a multiple pick.
 * Any app can answer the picker, so only `content:` addresses of other apps are kept: a `file:`
 * address or one of Lynket's own providers could hand one of Lynket's private files to the page.
 * The WebView's own parser needs the WebView provider, which tests do not have.
 */
internal fun pickedFiles(resultCode: Int, data: Intent?, ownPackage: String): Array<Uri>? {
  if (resultCode != Activity.RESULT_OK || data == null) return null
  val clip = data.clipData
  val picked = if (clip != null && clip.itemCount > 0) List(clip.itemCount) { clip.getItemAt(it).uri } else listOf(data.data)
  fun allowed(uri: Uri?): Boolean {
    if (uri == null || !uri.scheme.equals("content", ignoreCase = true)) return false
    // Android drops a user id in front of the authority ("0@...") before it finds the provider.
    val authority = uri.authority?.substringAfterLast('@') ?: return false
    return authority != ownPackage && !authority.startsWith("$ownPackage.") && !authority.startsWith("arun.com.chromer")
  }
  return picked.filter(::allowed).filterNotNull().toTypedArray().takeIf { it.isNotEmpty() }
}

/**
 * A picker for any openable file, with the MIME types the field accepts (its extensions turned into
 * types), and several files when the field takes several.
 */
internal fun genericPicker(params: WebChromeClient.FileChooserParams?): Intent {
  val entries = params?.acceptTypes.orEmpty()
    .flatMap { it.split(',') }
    .map { it.trim().lowercase() }
    .filter { it.isNotEmpty() }
  val types = entries.map { entry ->
    when {
      entry.startsWith(".") -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(entry.drop(1))
      '/' in entry -> entry
      else -> null
    }
  }
  return Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").apply {
    // A type that cannot be named would leave out a file the page asks for: then any file.
    val named = types.filterNotNull().distinct()
    if (named.isNotEmpty() && types.none { it == null } && "*/*" !in named) putExtra(Intent.EXTRA_MIME_TYPES, named.toTypedArray())
    if (params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
  }
}
