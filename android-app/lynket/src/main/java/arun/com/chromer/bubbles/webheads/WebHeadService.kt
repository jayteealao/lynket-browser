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

package arun.com.chromer.bubbles.webheads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.ViewConfiguration
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.browser.customtabs.CustomTabsCallback
import androidx.browser.customtabs.CustomTabsSession
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import arun.com.chromer.R
import arun.com.chromer.browsing.article.ArticlePreloader
import arun.com.chromer.browsing.customtabs.CustomTabManager
import arun.com.chromer.browsing.newtab.NewTabDialogActivity
import arun.com.chromer.bubbles.BubbleKey
import arun.com.chromer.bubbles.BubbleRegistry
import arun.com.chromer.bubbles.webheads.motion.HeadPageTracker
import arun.com.chromer.bubbles.webheads.motion.PageSignal
import arun.com.chromer.bubbles.webheads.motion.TrashTick
import arun.com.chromer.bubbles.webheads.motion.WebHeadHost
import arun.com.chromer.bubbles.webheads.motion.WebHeadMotion
import arun.com.chromer.bubbles.webheads.motion.WebHeadState
import arun.com.chromer.bubbles.webheads.motion.WebHeadsController
import arun.com.chromer.bubbles.webheads.overlay.OverlayWindow
import arun.com.chromer.bubbles.webheads.ui.TrashTarget
import arun.com.chromer.bubbles.webheads.ui.WebHeadBubble
import arun.com.chromer.bubbles.webheads.ui.WebHeadGestures
import arun.com.chromer.bubbles.webheads.ui.context.WebHeadContextActivity
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.data.website.WebsiteRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.settings.Preferences
import arun.com.chromer.shared.Constants
import arun.com.chromer.shared.Constants.ACTION_OPEN_CONTEXT_ACTIVITY
import arun.com.chromer.shared.Constants.ACTION_OPEN_NEW_TAB
import arun.com.chromer.shared.Constants.ACTION_STOP_WEBHEAD_SERVICE
import arun.com.chromer.shared.Constants.EXTRA_KEY_FROM_AMP
import arun.com.chromer.shared.Constants.EXTRA_KEY_MINIMIZE
import arun.com.chromer.shared.Constants.NO_COLOR
import arun.com.chromer.shared.Privacy
import arun.com.chromer.tabs.privacy
import arun.com.chromer.ui.theme.ChromerThemeFromSettings
import arun.com.chromer.util.Utils
import arun.com.chromer.util.events.Event
import arun.com.chromer.util.events.EventBus
import dagger.hilt.android.AndroidEntryPoint
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/**
 * Floating web heads. Each head and the trash is a small overlay window with Compose content;
 * [WebHeadsController] moves them with the same springs as the earlier View web heads.
 */
@AndroidEntryPoint
class WebHeadService : OverlayService(), CustomTabManager.ConnectionCallback, WebHeadHost, WebHeadGestures {

  @Inject
  lateinit var websiteRepository: WebsiteRepository

  @Inject
  lateinit var articlePreloader: ArticlePreloader

  @Inject
  lateinit var eventBus: EventBus

  @Inject
  lateinit var bubbleRegistry: BubbleRegistry

  @Inject
  lateinit var webHeadRows: WebHeadRows

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

  /** The page state of each head; its limits run on [serviceScope], so they end with the service. */
  private val pageTracker = HeadPageTracker(serviceScope)

  /** Runs the motion of the heads, at the animator duration scale of the moment. */
  @VisibleForTesting
  internal var motionScope: CoroutineScope? = null
    private set

  /** The system animator duration scale; "Remove animations" makes it 0. */
  private var animatorScale = 1f

  /** Keeps [animatorScale] current, so a change of the setting applies to the next motion of a head. */
  private val animatorScaleObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
    override fun onChange(selfChange: Boolean) {
      animatorScale = readAnimatorScale()
    }
  }

  private fun readAnimatorScale(): Float =
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

  /**
   * The head size, read once when the heads start: every head and every position uses it, and a
   * change of the size setting applies from the next start of the web heads.
   */
  @VisibleForTesting
  internal var headDp = WebHeadMotion.HEAD_DP
    private set

  private val headWindows = HashMap<String, OverlayWindow>()
  private var trashWindow: OverlayWindow? = null

  @VisibleForTesting
  internal var controller: WebHeadsController? = null
    private set

  /** Every overlay window this service shows now (heads, then the trash). */
  @VisibleForTesting
  internal val overlayWindows: List<OverlayWindow>
    get() = headWindows.values.toList() + listOfNotNull(trashWindow)

  private val notificationActionReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
      when (intent.action) {
        ACTION_STOP_WEBHEAD_SERVICE -> stopService()
        ACTION_OPEN_CONTEXT_ACTIVITY -> openContextActivity()
        ACTION_OPEN_NEW_TAB -> {
          val newTabIntent = Intent(context, NewTabDialogActivity::class.java)
          newTabIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
          context.startActivity(newTabIntent)
        }
      }
    }
  }

  private var customTabConnected = false

  /** Whether the Custom Tab session is connected, so a head's page can be hinted at once. */
  @VisibleForTesting
  internal val tabSessionConnected: Boolean get() = customTabConnected

  /**
   * The head whose page the Custom Tab shows last: a navigation event of the shared tab session
   * names no address, so it belongs to the head opened last.
   */
  private var lastOpenedHeadUrl: String? = null

  override fun onBind(intent: Intent): IBinder? = null

  override fun getNotificationId(): Int = 1

  override fun getNotification(): Notification {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val channel = NotificationChannel(
        WebHeadService::class.java.name,
        getString(R.string.web_heads_service),
        NotificationManager.IMPORTANCE_MIN
      )
      channel.description = getString(R.string.web_heads_channel_description)
      (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager?)?.createNotificationChannel(channel)
    }

    var flags = PendingIntent.FLAG_UPDATE_CURRENT
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      flags = flags or PendingIntent.FLAG_IMMUTABLE
    }
    // Package-scoped, so only this app's not-exported receiver gets them.
    val contentIntent = PendingIntent.getBroadcast(this, 0, Intent(ACTION_STOP_WEBHEAD_SERVICE).setPackage(packageName), flags)
    val contextActivity = PendingIntent.getBroadcast(this, 0, Intent(ACTION_OPEN_CONTEXT_ACTIVITY).setPackage(packageName), flags)
    val newTab = PendingIntent.getBroadcast(this, 0, Intent(ACTION_OPEN_NEW_TAB).setPackage(packageName), flags)

    val notification = NotificationCompat.Builder(this, WebHeadService::class.java.name)
      .setSmallIcon(R.drawable.ic_chromer_notification)
      .setPriority(NotificationCompat.PRIORITY_MIN)
      .setContentText(getString(R.string.tap_close_all))
      .setColor(ContextCompat.getColor(this, R.color.colorPrimary))
      .addAction(R.drawable.ic_add, getText(R.string.open_new_tab), newTab)
      .addAction(R.drawable.ic_list, getText(R.string.manage), contextActivity)
      .setContentTitle(getString(R.string.web_heads_service))
      .setContentIntent(contentIntent)
      .setAutoCancel(false)
      .setLocalOnly(true)
      .build()

    notification.flags = notification.flags or Notification.FLAG_FOREGROUND_SERVICE
    return notification
  }

  override fun onCreate() {
    super.onCreate()
    if (!Settings.canDrawOverlays(this) || !foregroundStarted) {
      // onStartCommand opens the link in a tab when the foreground start was refused.
      return
    }
    createController()
    bindToCustomTabSession()
    collectEvents()
    registerReceivers()
  }

  /**
   * Handles close requests from the web head list and colour changes from settings until the
   * service stops. The collector subscribes before [onCreate] returns, so an event sent right after
   * the service starts is not lost.
   */
  private fun collectEvents() {
    serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
      eventBus.observe<Event.WebHeadEvent>().collect { event ->
        when (event) {
          is Event.WebHeadEvent.CloseRequested -> controller?.close(event.url)
          is Event.WebHeadEvent.ColourChanged ->
            if (event.colour != NO_COLOR) controller?.all?.forEach { it.colour = Color(event.colour) }
          else -> Unit
        }
      }
    }
    // A browser chosen while heads are open: the session moves to it at once, so a head's page is
    // hinted to, and opens in, the new browser. Choosing the system web view sends the same event;
    // the stored browser stays, so the session binds to it again, and pages open in the web view.
    serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
      eventBus.observe<Event.SettingsEvent.ProviderChanged>().collect { bindToCustomTabSession() }
    }
  }

  private fun createController() {
    animatorScale = readAnimatorScale()
    contentResolver.registerContentObserver(
      Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
      false,
      animatorScaleObserver,
    )
    val scope = CoroutineScope(
      SupervisorJob() + AndroidUiDispatcher.Main + object : MotionDurationScale {
        // "Remove animations" settles heads at once; a motion reads the scale when it starts.
        override val scaleFactor: Float get() = animatorScale
      }
    )
    motionScope = scope
    val metrics = resources.displayMetrics
    val density = metrics.density
    val viewConfiguration = ViewConfiguration.get(this)
    headDp = headSizeDp()
    val controller = WebHeadsController(
      host = this,
      scope = scope,
      dispWidth = metrics.widthPixels,
      dispHeight = metrics.heightPixels,
      density = density,
      screenWidthDp = resources.configuration.screenWidthDp,
      headWindowPx = ((headDp + WebHeadMotion.HEAD_WINDOW_INSET_DP * 2) * density + 0.5f).toInt(),
      trashWindowPx = (WebHeadMotion.TRASH_WINDOW_DP * density + 0.5f).toInt(),
      touchSlop = viewConfiguration.scaledTouchSlop.toFloat(),
      minFlingVelocity = viewConfiguration.scaledMinimumFlingVelocity.toFloat(),
      spawnOnRight = Preferences.get(this).webHeadsSpawnLocation() == 1,
      closeOnOpen = { Preferences.get(this).webHeadsCloseOnOpen() },
    )
    this.controller = controller
    trashWindow = OverlayWindow(this, overlayOwner, touchable = false, controller.trashX, controller.trashY) {
      ChromerThemeFromSettings { TrashTarget(controller.trash) }
    }.also { it.add() }
  }

  private fun headSizeDp(): Float =
    if (Preferences.get(this).webHeadsSize() == 2) WebHeadMotion.SMALL_HEAD_DP else WebHeadMotion.HEAD_DP

  override fun onDestroy() {
    Timber.d("Exiting webhead service")
    serviceScope.cancel()
    removeOverlay()
    // The manager lives in the companion: it lets go of this service, and the companion of it.
    customTabManager?.let {
      it.unbindCustomTabsService(this)
      it.clearCallbacks()
    }
    customTabManager = null
    unregisterReceivers()
    super.onDestroy()
  }

  private fun removeOverlay() {
    controller?.removeAll()
    bubbleRegistry.list(BrowsingMode.WebHeads).forEach { bubbleRegistry.remove(it.key) }
    // No head is left: an open web head list closes.
    webHeadRows.publish(emptyList())
    headWindows.values.forEach { it.remove() }
    headWindows.clear()
    trashWindow?.remove()
    trashWindow = null
    motionScope?.let {
      it.cancel()
      contentResolver.unregisterContentObserver(animatorScaleObserver)
    }
    motionScope = null
    controller = null
  }

  override fun onOverlayPermissionRevoked() {
    removeOverlay()
    super.onOverlayPermissionRevoked()
  }

  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    val metrics = resources.displayMetrics
    controller?.updateDisplay(metrics.widthPixels, metrics.heightPixels, newConfig.screenWidthDp)
    controller?.let { trashWindow?.move(it.trashX, it.trashY) }
  }

  /**
   * The web heads notification lives only while a head does. A start that leaves no head, as when
   * Android restarts the service with no link after its process was killed, stops the service,
   * removes the notification and asks Android not to restart it.
   */
  override fun onStartOverlay(intent: Intent?, flags: Int, startId: Int): Int {
    // The base service already ran the overlay check: with the permission off, its message names
    // the cause that Open Settings fixes, and no head is added over a refused overlay.
    if (!foregroundStarted) {
      openInTabInstead(intent)
      stopSelf()
      return START_NOT_STICKY
    }
    processIntent(intent)
    if ((controller?.size ?: 0) == 0) {
      Timber.d("Web heads started with no head; stopping")
      stopService()
      return START_NOT_STICKY
    }
    return START_STICKY
  }

  /** The system refused the foreground start: the link opens in a browsing tab with a message. */
  private fun openInTabInstead(intent: Intent?) {
    val url = intent?.dataString ?: return
    Timber.e("Web heads could not start; opening %s in a tab", url)
    Toast.makeText(this, R.string.web_heads_start_failed, Toast.LENGTH_LONG).show()
    tabsManager.openBrowsingTab(
      this,
      Website(url),
      smart = true,
      fromNewTab = false,
      privacy = intent.privacy(),
    )
  }

  private fun processIntent(intent: Intent?) {
    if (intent == null || intent.dataString == null) return

    val isForMinimized = intent.getBooleanExtra(EXTRA_KEY_MINIMIZE, false)
    val isFromAmp = intent.getBooleanExtra(EXTRA_KEY_FROM_AMP, false)
    val isIncognito = intent.privacy().isIncognito

    val urlToLoad = intent.dataString.orEmpty()
    if (TextUtils.isEmpty(urlToLoad)) {
      Toast.makeText(this, R.string.invalid_link, Toast.LENGTH_SHORT).show()
      return
    }
    val controller = controller ?: return
    val existing = controller[urlToLoad]
    if (existing == null) {
      addWebHead(controller, urlToLoad, isFromAmp, isIncognito)
    } else if (existing.incognito != isIncognito || existing.destroyed) {
      // The link came in the other mode, or while its head closes on the trash: its head is
      // replaced by one in the requested mode, so the link is not lost. The old entry goes without
      // the closed-on-purpose mark.
      bubbleRegistry.remove(BubbleKey.of(BrowsingMode.WebHeads, urlToLoad, existing.incognito))
      showHead(controller.replace(urlToLoad, isFromAmp, isIncognito), isIncognito)
    } else if (!isForMinimized) {
      Toast.makeText(this, R.string.already_loaded, Toast.LENGTH_SHORT).show()
    }
  }

  private fun addWebHead(controller: WebHeadsController, url: String, isFromAmp: Boolean, isIncognito: Boolean) {
    showHead(controller.add(url, isFromAmp, isIncognito), isIncognito)
  }

  /** Starts what a new head on screen needs: its page state, its entry, its colour and its page details. */
  private fun showHead(head: WebHeadState, isIncognito: Boolean) {
    val url = head.url
    pageTracker.start(head)
    bubbleRegistry.add(BrowsingMode.WebHeads, url, isIncognito)
    val userColour = Preferences.get(this).webHeadColor()
    if (userColour != ContextCompat.getColor(this, R.color.web_head_color)) {
      head.colour = Color(userColour)
    }
    preLoadForArticle(head)
    doExtraction(head, isIncognito)
    publishRows()
  }

  /** Publishes the open heads, newest first, for the web head list. */
  private fun publishRows() {
    val controller = controller ?: return
    webHeadRows.publish(
      bubbleRegistry.list(BrowsingMode.WebHeads).asReversed().mapNotNull { entry ->
        controller[entry.url]?.let { WebHeadRow(it.website, it.incognito, it.fromAmp) }
      }
    )
  }

  // region Windows

  override fun addHeadWindow(head: WebHeadState, x: Int, y: Int) {
    val size = headDp.dp
    headWindows[head.url] = OverlayWindow(this, overlayOwner, touchable = true, x, y) {
      ChromerThemeFromSettings { WebHeadBubble(head, size, this) }
    }.also { it.add() }
  }

  override fun moveHeadWindow(head: WebHeadState, x: Int, y: Int) {
    headWindows[head.url]?.move(x, y)
  }

  override fun setHeadWindowVisible(head: WebHeadState, visible: Boolean) {
    headWindows[head.url]?.visible = visible
  }

  override fun removeHeadWindow(head: WebHeadState) {
    pageTracker.drop(head)
    headWindows.remove(head.url)?.remove()
  }

  // endregion

  // region Gestures

  override fun onDown(head: WebHeadState, raw: Offset) {
    controller?.onTouchDown(head, raw.x, raw.y)
  }

  override fun onMove(head: WebHeadState, raw: Offset) {
    controller?.onTouchMove(head, raw.x, raw.y)
  }

  override fun onUp(head: WebHeadState, velocity: Offset, raw: Offset, tap: Boolean) {
    val controller = controller ?: return
    controller.onTouchUp(head, velocity.x, velocity.y, raw.x, raw.y)
    if (tap) controller.onTap(head)
  }

  override fun onLongPress(head: WebHeadState) {
    controller?.onLongPress(head)
  }

  override fun onCancel(head: WebHeadState) {
    controller?.onTouchCancel(head)
  }

  override fun onOpen(head: WebHeadState) {
    controller?.openWithoutTouch(head)
  }

  override fun onShowList(head: WebHeadState) {
    controller?.showListWithoutTouch(head)
  }

  override fun onClose(head: WebHeadState) {
    controller?.destroy(head, receiveCallback = true)
  }

  override fun onHeadClick(head: WebHeadState) {
    lastOpenedHeadUrl = head.url
    tabsManager.openUrl(this, head.website, true, true, false, head.fromAmp, Privacy.of(head.incognito))
    if (Preferences.get(this).webHeadsCloseOnOpen()) {
      controller?.destroy(head, receiveCallback = true)
    }
    controller?.hideTrash()
  }

  override fun onHeadsLongPress() {
    openContextActivity()
  }

  override fun onTrashShown(shown: Boolean) {
    trashWindow?.touchable = shown
  }

  override fun onTrashTick(head: WebHeadState, tick: TrashTick) {
    headWindows[head.url]?.view?.performHapticFeedback(tick.feedbackConstant())
  }

  /** Only a close by the person gets here: a service stop removes its heads with no callback. */
  override fun onHeadDestroyed(head: WebHeadState, isLastHead: Boolean) {
    val key = BubbleKey.of(BrowsingMode.WebHeads, head.url, head.incognito)
    bubbleRegistry.markClosedOnPurpose(key)
    bubbleRegistry.remove(key)
    if (isLastHead) {
      // A link that arrives while the trash scales out adds a head, which keeps the service; a
      // start the system still holds keeps it too.
      val stopWhenStillEmpty = { if (controller?.isEmpty != false) stopServiceUnlessStartedAgain() }
      controller?.exitTrash { stopWhenStillEmpty() } ?: stopWhenStillEmpty()
    } else if (!Preferences.get(this).articleMode()) {
      preLoadUrl("")
    }
    publishRows()
    eventBus.tryEmit(Event.WebHeadEvent.Closed(head.website.url))
  }

  // endregion

  /**
   * Reads the details of the site of [head]: its title, icon and colour. The end of the page fetch
   * also finishes the head's page state: a fetched page is loaded, a fetch that failed is failed.
   */
  private fun finishFromTheNetwork(head: WebHeadState, isIncognito: Boolean) {
    serviceScope.launch {
      val fetched = try {
        websiteRepository.fetchWebsite(head.url, Privacy.of(isIncognito)).flowOn(Dispatchers.IO).first()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Timber.e(e)
        null
      }
      pageTracker.finish(head, PageSignal.SiteDetails, fetched?.fetchFailed ?: true)
    }
  }

  private fun doExtraction(head: WebHeadState, isIncognito: Boolean) {
    val webHeadUrl = head.url
    val lookups = websiteRepository.lookUpWebsite(webHeadUrl, Privacy.of(isIncognito))
    serviceScope.launch {
      try {
        lookups
          .flowOn(Dispatchers.IO)
          // The heads and their map belong to the main thread.
          .onEach { lookup ->
            withContext(Dispatchers.Main) {
              onSiteLoaded(webHeadUrl, lookup.website)
              if (lookup.fromNetwork) pageTracker.finish(head, PageSignal.SiteDetails, lookup.fetchFailed)
            }
            // Details already known say nothing of the page: the head stays loading until the
            // page is read from the network.
            if (!lookup.fromNetwork) finishFromTheNetwork(head, isIncognito)
          }
          .map { lookup ->
            iconStep { websiteRepository.getWebsiteRoundIconAndColor(lookup.website, Privacy.of(isIncognito)) }
          }
          .flowOn(Dispatchers.IO)
          .catch { error ->
            Timber.e(error)
            pageTracker.finish(head, PageSignal.SiteDetails, failed = true)
          }
          .collect { iconAndColor ->
            if (iconAndColor == null) return@collect
            controller?.get(webHeadUrl)?.let { shown ->
              // A site without an icon gives no drawable; the head keeps the first letter.
              iconAndColor.first?.let { icon -> iconStep { shown.favicon = icon.toBitmap().asImageBitmap() } }
              if (iconAndColor.second != Constants.NO_COLOR) shown.colour = Color(iconAndColor.second)
            }
          }
      } catch (e: Exception) {
        Timber.e(e)
        pageTracker.finish(head, PageSignal.SiteDetails, failed = true)
      }
    }
  }

  /**
   * Runs [step], which reads or draws a head's icon or colour. A failure is logged and gives null:
   * the head keeps its first letter, and its page state is left to the reads of the page itself.
   */
  private inline fun <T> iconStep(step: () -> T): T? = try {
    step()
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    Timber.e(e, "Web head icon not shown")
    null
  }

  /** The details of the site of [webHeadUrl] arrived: its head and the web head list take them. */
  @VisibleForTesting
  internal fun onSiteLoaded(webHeadUrl: String, website: Website) {
    controller?.get(webHeadUrl)?.let { head ->
      head.website = website
      warmUp(head)
      publishRows()
      eventBus.tryEmit(Event.WebHeadEvent.WebsiteUpdated(website))
    }
  }

  private fun bindToCustomTabSession() {
    customTabManager?.let {
      Timber.d("Severing existing connection")
      it.unbindCustomTabsService(this)
      // A late callback of the old connection must not reach this service and mark the new
      // session disconnected.
      it.clearCallbacks()
    }
    // Hints wait for the new session.
    customTabConnected = false
    customTabManager = CustomTabManager()
    customTabManager?.setConnectionCallback(this)
    customTabManager?.setNavigationCallback(WebHeadNavigationCallback())
    if (customTabManager?.bindCustomTabsService(this) == true) {
      Timber.d("Binding successful")
    }
  }

  /**
   * Whether the head's page is hinted to the browser ahead of a tap. An incognito head never is:
   * the hint would reach the browser's normal profile. With aggressive loading on, the page already
   * loads in a background tab.
   */
  @VisibleForTesting
  internal fun preloads(head: WebHeadState): Boolean =
    !head.incognito && !Preferences.get(this).aggressiveLoading()

  private fun warmUp(head: WebHeadState) {
    if (!preloads(head)) return
    val url = head.website.preferredUrl()
    if (customTabConnected) preLoadUrl(url) else deferPreload(url)
  }

  private fun preLoadUrl(url: String) {
    if (!Preferences.get(this).articleMode()) {
      customTabManager?.mayLaunchUrl(Uri.parse(url))
    }
  }

  /** Whether the head's article is read and stored ahead of a tap: in article mode, never for an incognito head. */
  @VisibleForTesting
  internal fun preloadsArticle(head: WebHeadState): Boolean = !head.incognito && Preferences.get(this).articleMode()

  private fun preLoadForArticle(head: WebHeadState) {
    if (!preloadsArticle(head)) return
    articlePreloader.preloadArticle(Uri.parse(head.url), Privacy.of(head.incognito)) { success ->
      Timber.d("Head article preloaded: %b", success)
    }
  }

  /** Preloads [urlToLoad] after a short wait; the wait ends with the service, which cancels [serviceScope]. */
  @VisibleForTesting
  internal fun deferPreload(urlToLoad: String): Job = serviceScope.launch {
    delay(PRELOAD_DELAY_MS)
    preLoadUrl(urlToLoad)
  }

  /** Opens the web head list, which reads the open heads that [publishRows] keeps current. */
  private fun openContextActivity() {
    publishRows()
    ContextActivityHelper.open(this)
  }

  override fun onCustomTabsConnected() {
    customTabConnected = true
    Timber.d("Connected to custom tabs successfully")
  }

  override fun onCustomTabsDisconnected() {
    customTabConnected = false
  }

  private fun registerReceivers() {
    val notificationFilter = IntentFilter()
    notificationFilter.addAction(ACTION_STOP_WEBHEAD_SERVICE)
    notificationFilter.addAction(ACTION_OPEN_CONTEXT_ACTIVITY)
    notificationFilter.addAction(ACTION_OPEN_NEW_TAB)
    ContextCompat.registerReceiver(
      this,
      notificationActionReceiver,
      notificationFilter,
      ContextCompat.RECEIVER_NOT_EXPORTED
    )
  }

  private fun unregisterReceivers() {
    try {
      unregisterReceiver(notificationActionReceiver)
    } catch (ignored: IllegalArgumentException) {
      Timber.e(ignored)
    }
  }

  private object ContextActivityHelper {
    fun open(context: Context) {
      val intent = Intent(context, WebHeadContextActivity::class.java)
      // The list has a task of its own (an empty affinity in the manifest), so the clear reaches
      // only an older list, never the screens of Lynket's main task.
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
      context.startActivity(intent)
    }
  }

  /**
   * The Custom Tab opened from a head finished or failed its navigation: that head's page is loaded
   * or failed, unless another signal finished it first. Other events change nothing.
   */
  @VisibleForTesting
  internal fun onTabNavigation(navigationEvent: Int) {
    val failed = when (navigationEvent) {
      CustomTabsCallback.NAVIGATION_FINISHED -> false
      CustomTabsCallback.NAVIGATION_FAILED -> true
      else -> return
    }
    val head = lastOpenedHeadUrl?.let { controller?.get(it) } ?: return
    pageTracker.finish(head, PageSignal.Navigation, failed)
  }

  /** The tab session calls it on the main thread. */
  private inner class WebHeadNavigationCallback : CustomTabManager.NavigationCallback() {
    override fun onNavigationEvent(navigationEvent: Int, extras: Bundle?) {
      onTabNavigation(navigationEvent)
    }
  }

  companion object {
    const val MAX_VISIBLE_WEB_HEADS = WebHeadMotion.MAX_VISIBLE_WEB_HEADS
    private const val PRELOAD_DELAY_MS = 300L
    private var customTabManager: CustomTabManager? = null

    /** The tab manager the companion holds, for tests: none once the service ended. */
    @VisibleForTesting
    internal val heldTabManager: CustomTabManager? get() = customTabManager

    @JvmStatic
    fun getTabSession(): CustomTabsSession? {
      return customTabManager?.getSession()
    }
  }
}
