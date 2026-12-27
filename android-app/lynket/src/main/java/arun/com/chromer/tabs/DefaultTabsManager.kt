// Phase 8: Converted from RxJava to Kotlin Coroutines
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

package arun.com.chromer.tabs

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Context.ACTIVITY_SERVICE
import android.content.Intent
import android.content.Intent.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat.getColor
import arun.com.chromer.BuildConfig
import arun.com.chromer.R
import arun.com.chromer.appdetect.AppDetectionManager
import arun.com.chromer.appdetect.LinkSource
import arun.com.chromer.browsing.amp.AmpResolverActivity
import arun.com.chromer.browsing.article.ArticleActivity
import arun.com.chromer.browsing.backgroundloading.BackgroundLoadingStrategyFactory
import arun.com.chromer.browsing.customtabs.CustomTabActivity
import arun.com.chromer.browsing.customtabs.CustomTabs
import arun.com.chromer.browsing.newtab.NewTabDialogActivity
import arun.com.chromer.browsing.webview.WebViewActivity
import arun.com.chromer.browsing.webview.WebViewWarmUp
import arun.com.chromer.bubbles.FloatingBubble
import arun.com.chromer.bubbles.bubbleConversationId
import arun.com.chromer.bubbles.system.BubbleGate
import arun.com.chromer.bubbles.system.BubbleRefusal
import arun.com.chromer.bubbles.system.BubbleRefusedActivity
import arun.com.chromer.bubbles.system.NativeFloatingBubble
import arun.com.chromer.bubbles.webheads.WebHeadsFloatingBubble
import arun.com.chromer.data.apps.AppRepository
import arun.com.chromer.data.website.WebsiteRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.extenstions.isPackageInstalled
import arun.com.chromer.settings.Preferences
import arun.com.chromer.shared.Constants.EXTRA_KEY_BUBBLE_REFUSAL
import arun.com.chromer.shared.Constants.EXTRA_KEY_LINK_SOURCE_APP
import arun.com.chromer.shared.Constants.EXTRA_KEY_PRELOAD_TOKEN
import arun.com.chromer.shared.Constants.EXTRA_KEY_TOOLBAR_COLOR
import arun.com.chromer.shared.Constants.EXTRA_KEY_WEBSITE
import arun.com.chromer.shared.Constants.NO_COLOR
import arun.com.chromer.shared.Privacy
import arun.com.chromer.tabs.ui.TabsActivity
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.ui.browsing.showSecondaryBrowserError
import arun.com.chromer.util.WebUrl
import arun.com.chromer.util.SafeIntent
import arun.com.chromer.util.Utils
import arun.com.chromer.util.events.EventBus
import arun.com.chromer.util.events.Event
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
class DefaultTabsManager
@Inject
constructor(
  private val application: Application,
  private val preferences: Preferences,
  private val appDetectionManager: AppDetectionManager,
  private val appRepository: AppRepository,
  private val websiteRepository: WebsiteRepository,
  private val backgroundLoadingStrategyFactory: BackgroundLoadingStrategyFactory,
  private val eventBus: EventBus,
  private val nativeFloatingBubble: Provider<NativeFloatingBubble>,
  private val webHeadsFloatingBubble: Provider<WebHeadsFloatingBubble>,
  private val bubbleGate: BubbleGate,
  private val webViewWarmUp: WebViewWarmUp,
  private val incognitoTasks: IncognitoTasks,
  private val startingTasks: StartingTasks,
) : TabsManager {

  // A backstop: a failure that escapes an open below is logged, never thrown at the app.
  private val scope = CoroutineScope(
    SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> Timber.e(e, "A link open failed") },
  )

  override fun openUrl(
    context: Context,
    website: Website,
    fromApp: Boolean, // TODO Move to sealed classes
    fromWebHeads: Boolean,
    fromNewTab: Boolean,
    fromAmp: Boolean,
    privacy: Privacy,
    linkSource: LinkSource,
  ) {
    scope.launch(Dispatchers.IO) {
      try {
        openUrlInternal(
          context,
          website,
          fromApp,
          fromWebHeads,
          fromNewTab,
          fromAmp,
          privacy,
          linkSource,
        )
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        // Android refused the start, for example an address too large to pass. No address in the log.
        Timber.e(e, "Could not open a link")
        withContext(Dispatchers.Main) {
          Toast.makeText(context.applicationContext, R.string.link_open_failed, Toast.LENGTH_SHORT).show()
        }
      }
    }
  }

  /**
   * App-wide incognito (the tile) makes every link incognito, whatever the caller asked. Each public
   * entry calls this once and passes only the result to the private helpers, which never read the
   * setting for the link's mode again.
   */
  private fun resolve(requested: Privacy): Privacy =
    if (preferences.fullIncognitoMode()) Privacy.Incognito else requested

  private suspend fun openUrlInternal(
    context: Context,
    website: Website,
    fromApp: Boolean = true,
    fromWebHeads: Boolean = false,
    fromNewTab: Boolean = false,
    fromAmp: Boolean = false,
    privacy: Privacy,
    linkSource: LinkSource = LinkSource.NONE,
  ) {
    // App-wide incognito (the tile) makes every link incognito, on every path below.
    val resolved = resolve(privacy)
    // In web heads or native bubble mode the link opens in a bubble, unless a web head sent it.
    val mode = preferences.browsingMode()
    Timber.d("Open %s: mode=%s", website.url, mode)
    if (mode != BrowsingMode.SlideOver && !fromWebHeads) {
      openWebHeads(context, website, fromMinimize = fromAmp, fromAmp = false, privacy = resolved, linkSource = linkSource)
      return
    }

    // An open tab of this page in the same mode comes to the front; a tab of the other mode is
    // never reused for it.
    if (findTaskAndExecuteAction(context, website, activityNames = null, privacy = resolved) { it.moveToFront() }) {
      return
    }

    // Check if we should try to find AMP version of incoming url.
    if (preferences.ampMode() && !fromAmp) {
      if (website.hasAmp()) {
        // We already got the amp url, so open it in a browsing tab.
        openBrowsingTab(
          context,
          Website.Ampify(website),
          smart = true,
          fromNewTab = fromNewTab,
          activityNames = null,
          privacy = resolved,
          linkSource = linkSource,
          fromWebHead = fromWebHeads,
        )
        return
      } else if (!fromWebHeads) {
        // Open a proxy activity, attempt an extraction then open the AMP url if exists.
        val ampResolver = Intent(context, AmpResolverActivity::class.java).apply {
          data = website.preferredUri()
          // Its own task: a link from outside reaches BrowserInterceptActivity as the root of a
          // task, which it removes when it finishes (finishAndRemoveTask), and the resolver would
          // go with it before it can open the page.
          addFlags(FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
          putPrivacy(resolved)
          // The resolver opens the page later; it passes the app colour source on.
          if (linkSource.filtered.isNotEmpty()) {
            putExtra(EXTRA_KEY_LINK_SOURCE_APP, linkSource.filtered)
          }
        }
        context.startActivity(ampResolver)
        return
      }
    }

    if (preferences.articleMode()) {
      // Launch article mode
      openArticle(context, website, newTab = false, privacy = resolved, linkSource = linkSource)
      return
    }
    // If everything failed then launch normally in browsing activity.
    openBrowsingTab(
      context,
      website,
      smart = true,
      fromNewTab = fromNewTab,
      activityNames = null,
      privacy = resolved,
      linkSource = linkSource,
      fromWebHead = fromWebHeads,
    )
  }

  @TargetApi(Build.VERSION_CODES.LOLLIPOP)
  override fun reOrderTabByUrl(
    context: Context,
    website: Website,
    activityNames: List<String>?
  ): Boolean {
    return findTaskAndExecuteAction(context, website, activityNames) { task ->
      Timber.d("Moved tab to front $website")
      task.moveToFront()
    }
  }

  @TargetApi(Build.VERSION_CODES.LOLLIPOP)
  override fun finishTabByUrl(
    context: Context,
    website: Website,
    activityNames: List<String>?
  ): Boolean {
    // A tab whose browser died is finished too: here it is not reused, it goes.
    return findTaskAndExecuteAction(context, website, activityNames, reuse = false) { task ->
      Timber.d("Finishing task $website")
      task.finishAndRemoveTask()
    }
  }

  override fun reOrderTab(context: Context, tab: TabsManager.Tab): Boolean {
    if (tab.taskId == NO_TASK_ID) {
      return reOrderTabByUrl(context, Website(tab.url), listOf(tab.getTargetActivityName()))
    }
    val task = findTaskById(context, tab.taskId) ?: return false
    task.moveToFront()
    return true
  }

  override fun finishTab(context: Context, tab: TabsManager.Tab): Boolean {
    if (tab.taskId == NO_TASK_ID) {
      return finishTabByUrl(context, Website(tab.url), listOf(tab.getTargetActivityName()))
    }
    val task = findTaskById(context, tab.taskId) ?: return false
    task.finishAndRemoveTask()
    return true
  }

  /** The app task whose id is [taskId], or null when it is gone. */
  private fun findTaskById(context: Context, taskId: Int): ActivityManager.AppTask? = try {
    val am = context.getSystemService(ACTIVITY_SERVICE) as ActivityManager
    am.appTasks.orEmpty().firstOrNull { task ->
      DocumentUtils.getTaskInfoFromTask(task)?.let(DocumentUtils::taskIdOf) == taskId
    }
  } catch (e: Exception) {
    Timber.e(e)
    null
  }

  /**
   * Talks to activity manager and finds all active task. Then find a task that matches the input
   * criteria which is base url and optionally and preferred activity name the url belongs to.
   * Upon finding the task, executes {@param foundAction}. When [privacy] is given, only a task
   * whose incognito mark equals it matches. When [reuse] is true, a matching tab whose browser
   * died ([isDeadCustomTab]) is removed and the search goes on, so the link opens in a new tab.
   */
  private fun findTaskAndExecuteAction(
    context: Context,
    website: Website,
    activityNames: List<String>?,
    privacy: Privacy? = null,
    reuse: Boolean = true,
    foundAction: (task: ActivityManager.AppTask) -> Unit
  ): Boolean {
    try {
      val am = context.getSystemService(ACTIVITY_SERVICE) as ActivityManager
      if (Utils.isLollipopAbove()) {
        val appTasks = am.appTasks
        Timber.d("No of app tasks ${appTasks?.size}")
        for (task in appTasks) {
          val info = DocumentUtils.getTaskInfoFromTask(task)
          info?.let {
            try {
              val intent = info.baseIntent
              val url = intent.dataString
              val componentClassName = intent.component!!.className

              val urlMatches = url != null && website.matches(url)

              val taskComponentMatches = activityNames?.contains(componentClassName)
                ?: TabsManager.ALL_BROWSING_ACTIVITIES.contains(componentClassName)

              // The mark is read from the category too, which a task restored after a reboot keeps,
              // and a page made incognito by the setting from an unmarked intent counts as marked.
              val taskIncognito = intent.isMarkedIncognito() || DocumentUtils.taskIdOf(info) in incognitoTasks
              val modeMatches = privacy == null || taskIncognito == privacy.isIncognito

              if (taskComponentMatches && urlMatches && modeMatches) {
                if (reuse && isDeadCustomTab(info)) {
                  // Brought forward, it would only close itself and the link would be lost.
                  Timber.w("Removed a tab whose browser is gone")
                  task.finishAndRemoveTask()
                  continue
                }
                foundAction(task)
                return true
              }
            } catch (e: Exception) {
              Timber.e(e)
            }
          }
        }
      }
    } catch (e: Exception) {
      Timber.e(e)
    }
    return false
  }

  /**
   * A Custom Tab task whose browser's page is gone (the browser was stopped): only Lynket's
   * Custom Tab activity is left in it, on top. A tab this process is starting looks the same for a
   * moment, so it is never taken for dead.
   */
  private fun isDeadCustomTab(info: ActivityManager.RecentTaskInfo): Boolean {
    val customTab = CustomTabActivity::class.java.name
    return info.baseIntent.component?.className == customTab &&
      info.numActivities <= 1 &&
      info.topActivity?.className == customTab &&
      DocumentUtils.taskIdOf(info) !in startingTasks
  }

  override fun minimizeTabByUrl(url: String, fromClass: String, privacy: Privacy) {
    eventBus.tryEmit(Event.TabEvent.Minimized(url, getTabType(fromClass), privacy.isIncognito))
    if (preferences.browsingMode() != BrowsingMode.SlideOver || preferences.minimizeToWebHead()) {
      // When minimizing, don't try to handle aggressive loading cases.
      openWebHeads(application, website = Website(url), fromMinimize = true, privacy = privacy)
    }
  }

  override suspend fun processIncomingIntent(
    activity: Activity,
    intent: Intent
  ) {
    try {
      withContext(Dispatchers.IO) {
        // Safety check against malicious intents
        val safeIntent = SafeIntent(intent)
        val url = safeIntent.dataString ?: return@withContext
        // An explicit intent can carry any scheme; only web links open (never javascript:, file:,
        // content: or intent:). The scheme is logged, never the link.
        if (!WebUrl.hasWebScheme(url)) {
          Timber.w("Refused a link with scheme %s", Uri.parse(url).scheme)
          return@withContext
        }
        var proceed = true
        // Find the app this link came from, for per-app rules and the app-based toolbar colour.
        val linkSource = if (preferences.perAppSettings() || preferences.isAppBasedToolbar()) {
          appDetectionManager.detectLinkSource()
        } else {
          LinkSource.NONE
        }
        // The first thing to check is if we should blacklist.
        if (preferences.perAppSettings()) {
          val lastApp = linkSource.nonFiltered
          if (lastApp.isNotEmpty()) {
            val blacklisted = appRepository.isPackageBlacklisted(lastApp)
            val incognito = !blacklisted && appRepository.isPackageIncognito(lastApp)
            Timber.d("Per-app rule for %s: blacklisted=%b incognito=%b", lastApp, blacklisted, incognito)
            if (blacklisted) {
              withContext(Dispatchers.Main) {
                doBlacklistAction(activity, safeIntent)
              }
              proceed = false
            } else if (incognito) {
              // Awaited, as the normal open below: the intercept screen finishes its task as soon
              // as this returns, and a tab started after that would be lost.
              doIncognitoAction(activity, url, linkSource)
              proceed = false
            }
          }
        }

        if (proceed) {
          openUrlInternal(activity, Website(url), fromApp = false, privacy = Privacy.Normal, linkSource = linkSource)
        }
        // The page engine starts after the link has opened, so its start does not compete with the
        // open of the bubble or the window. It starts once per process, so the check of the mode,
        // which reads the installed browsers, runs only until then.
        if (!webViewWarmUp.isStarted && opensInWebView()) webViewWarmUp.warmUp()
      }
    } catch (e: Exception) {
      Timber.e(e, "Critical error when processing incoming intent")
    }
  }

  @TargetApi(Build.VERSION_CODES.LOLLIPOP)
  override fun openArticle(
    context: Context,
    website: Website,
    newTab: Boolean,
    privacy: Privacy,
  ) = openArticle(context, website, newTab, resolve(privacy), LinkSource.NONE)

  /** [privacy] is the resolved mode: app-wide incognito makes an article incognito too. */
  private fun openArticle(
    context: Context,
    website: Website,
    newTab: Boolean,
    privacy: Privacy,
    linkSource: LinkSource,
  ) {
    val reordered = findTaskAndExecuteAction(context, website, listOf(ArticleActivity::class.java.name), privacy = privacy) {
      it.moveToFront()
    }
    if (!reordered) {
      val intent = Intent(context, ArticleActivity::class.java).apply {
        data = website.preferredUri()
        if (context !is Activity) {
          addFlags(FLAG_ACTIVITY_NEW_TASK)
        }
        if (newTab || Preferences.get(context).mergeTabs()) {
          addFlags(FLAG_ACTIVITY_NEW_DOCUMENT)
          addFlags(FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        putPrivacy(privacy)
        putExtra(EXTRA_KEY_TOOLBAR_COLOR, customizedWebsiteColor(website, linkSource, privacy))
      }
      context.startActivity(intent)
    }
  }

  @TargetApi(Build.VERSION_CODES.LOLLIPOP)
  override fun openBrowsingTab(
    context: Context,
    website: Website,
    smart: Boolean,
    fromNewTab: Boolean,
    activityNames: List<String>?,
    privacy: Privacy,
    linkSource: LinkSource,
  ) {
    openBrowsingTab(context, website, smart, fromNewTab, activityNames, resolve(privacy), linkSource, extras = null)
  }

  /**
   * Returns false when an existing tab of [website] came to the front instead of a new one.
   * [privacy] is the resolved mode. [fromWebHead] is true for a link a web head opened, which keeps the web view when incognito.
   */
  private fun openBrowsingTab(
    context: Context,
    website: Website,
    smart: Boolean,
    fromNewTab: Boolean,
    activityNames: List<String>?,
    privacy: Privacy,
    linkSource: LinkSource,
    extras: Bundle? = null,
    fromWebHead: Boolean = false,
  ): Boolean {
    // Only a tab of the same mode is reused: an incognito link never brings a normal tab forward,
    // nor a normal link an incognito one.
    val reordered = smart && findTaskAndExecuteAction(context, website, activityNames, privacy = privacy) { task ->
      task.moveToFront()
    }

    if (!reordered) {

      val browsingActivity = if (shouldUseWebView(privacy, fromWebHead)) {
        Intent(context, WebViewActivity::class.java)
      } else {
        Intent(context, CustomTabActivity::class.java)
      }.apply {
        data = website.preferredUri()
        putExtra(EXTRA_KEY_WEBSITE, website)
        putExtra(EXTRA_KEY_TOOLBAR_COLOR, customizedWebsiteColor(website, linkSource, privacy))
        putPrivacy(privacy)
        extras?.let(::putExtras)
      }

      if (preferences.mergeTabs() || fromNewTab) {
        browsingActivity.addFlags(FLAG_ACTIVITY_NEW_DOCUMENT)
        browsingActivity.addFlags(FLAG_ACTIVITY_MULTIPLE_TASK)
      }
      if (context !is Activity) {
        browsingActivity.addFlags(FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(browsingActivity)
    }
    return !reordered
  }

  override fun openOverlayRefused(
    context: Context,
    website: Website,
    privacy: Privacy,
    linkSource: LinkSource,
  ) {
    overlayRefused(context, website, resolve(privacy), linkSource)
  }

  private fun overlayRefused(context: Context, website: Website, privacy: Privacy, linkSource: LinkSource) {
    // No address in the log: the event is enough to see the refusal on a device.
    Timber.w("Overlay permission is off; the link opens in a tab")
    refusedBubble(context, website, BubbleRefusal.OVERLAY_OFF, privacy, linkSource)
  }

  /**
   * The page opens in a tab, which then shows the message (see BrowsingActivity). When the tab of
   * this page already exists and only comes to the front, the message starts in a task of its own.
   */
  override fun openRefusedBubble(
    context: Context,
    website: Website,
    refusal: BubbleRefusal,
    privacy: Privacy,
    linkSource: LinkSource,
  ) = refusedBubble(context, website, refusal, resolve(privacy), linkSource)

  /** [privacy] is the resolved mode. */
  private fun refusedBubble(
    context: Context,
    website: Website,
    refusal: BubbleRefusal,
    privacy: Privacy,
    linkSource: LinkSource,
  ) {
    val extras = Bundle().apply { putString(EXTRA_KEY_BUBBLE_REFUSAL, refusal.name) }
    val opened = openBrowsingTab(
      context,
      website,
      smart = true,
      fromNewTab = false,
      activityNames = null,
      privacy = privacy,
      linkSource = linkSource,
      extras = extras,
    )
    if (!opened) {
      context.startActivity(BubbleRefusedActivity.intent(context, refusal, newTask = true))
    }
  }

  // The page engine starts early only for a link that will show in a web view: a bubble or a Web View tab.
  private fun opensInWebView(): Boolean =
    preferences.browsingMode() == BrowsingMode.NativeBubbles || shouldUseWebView(Privacy.Normal)

  override fun shouldUseWebView(privacy: Privacy): Boolean = shouldUseWebView(resolve(privacy), fromWebHead = false)

  /**
   * Where a link that opens in a tab shows:
   * - the app's web view when the person chose it, or when no browser supports Custom Tabs;
   * - a normal Custom Tab for a normal link;
   * - for an incognito link (or any link in full incognito mode), an ephemeral Custom Tab when the
   *   person's browser can open one, else the app's web view;
   * - the app's web view for an incognito link a web head opened, as web heads keep their web view.
   *
   * [privacy] is the resolved mode, so full incognito mode is already in it.
   */
  private fun shouldUseWebView(privacy: Privacy, fromWebHead: Boolean): Boolean {
    if (preferences.useWebView()) return true
    val supporting = CustomTabs.getCustomTabSupportingPackages(application)
    if (supporting.isEmpty()) return true
    if (!privacy.isIncognito) return false
    if (fromWebHead) return true
    // The browser is picked from the list above, so the installed browsers are listed once.
    return !CustomTabs.isEphemeralSupported(application, CustomTabs.customTabPackageAmong(application, supporting))
  }

  override fun openWebHeads(
    context: Context,
    website: Website,
    fromMinimize: Boolean,
    fromAmp: Boolean,
    privacy: Privacy,
  ) = openWebHeads(context, website, fromMinimize, fromAmp, resolve(privacy), LinkSource.NONE)

  /**
   * Native bubble mode opens a bubble; every other mode opens a web head, a minimize from
   * slide-over mode too. Returns false when it could not show, so the caller opens a tab.
   * The one mode value picks the class here, so no factory stands between a caller and a bubble: a
   * new mode adds its row to this choice.
   */
  private fun openBubble(
    mode: BrowsingMode,
    website: Website,
    fromMinimize: Boolean,
    fromAmp: Boolean,
    privacy: Privacy,
    context: Context,
    @ColorInt color: Int,
    @ColorInt siteColor: Int,
  ): Boolean {
    val bubble: FloatingBubble = when (mode) {
      BrowsingMode.NativeBubbles -> nativeFloatingBubble.get()
      BrowsingMode.WebHeads, BrowsingMode.SlideOver -> webHeadsFloatingBubble.get()
    }
    // The two colours go by name: both are colour ints with the same "none" value.
    return bubble.openBubble(website, fromMinimize, fromAmp, privacy, context, color = color, siteColor = siteColor)
  }

  private fun openWebHeads(
    context: Context,
    website: Website,
    fromMinimize: Boolean,
    fromAmp: Boolean,
    privacy: Privacy,
    linkSource: LinkSource,
  ) {
    // [privacy] is the resolved mode: app-wide incognito makes every bubble incognito, as a tab.
    val isIncognito = privacy.isIncognito
    val url = website.preferredUrl()
    val mode = preferences.browsingMode()
    val nativeBubble = mode == BrowsingMode.NativeBubbles

    if (nativeBubble && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      // Android would not show the bubble: open the page in a tab now and say why.
      val refusal = bubbleGate.refusal(bubbleConversationId(website.url, isIncognito))
      if (refusal != null) {
        Timber.w("Bubble refused (%s); opening %s in a tab", refusal, website.url)
        refusedBubble(context, website, refusal, privacy, linkSource)
        return
      }
    }

    if (!nativeBubble && !Utils.isOverlayGranted(context)) {
      // Web heads cannot draw: the page opens in one tab, and aggressive loading adds no second.
      overlayRefused(context, website, privacy, linkSource)
      return
    }

    // One read of the site colour serves the bubble's colour and its page's bars.
    val site = siteColour(website, privacy)
    val opened = openBubble(
      mode,
      website,
      fromMinimize,
      fromAmp,
      privacy,
      context,
      color = customizedWebsiteColor(website, linkSource, privacy, site),
      siteColor = if (isIncognito) NO_COLOR else site,
    )
    if (!opened) {
      // The bubble could not show; the page opens in a tab instead of being lost.
      openBrowsingTab(context, website, smart = true, fromNewTab = false, activityNames = null, privacy = privacy, linkSource = linkSource, extras = null)
      return
    }

    // The background tab of a web head follows the web head: an incognito one keeps the web view.
    val shouldUseWebView = shouldUseWebView(privacy, fromWebHead = true)

    // If this command was not issued for minimizing, then attempt aggressive loading.
    if (preferences.aggressiveLoading() && !fromMinimize) {
      when {
        // An incognito article is never read ahead: the read would store it.
        preferences.articleMode() -> if (!isIncognito) backgroundLoadingStrategyFactory[ARTICLE].prepare(url, privacy)
        else -> {
          val strategy = backgroundLoadingStrategyFactory[if (shouldUseWebView) WEB_VIEW else CUSTOM_TAB]
          // Only the tab started here carries the token, so only it goes to the back.
          val token = strategy.prepare(url, privacy)
          val extras = token?.let { Bundle().apply { putString(EXTRA_KEY_PRELOAD_TOKEN, it) } }
          val started = try {
            openBrowsingTab(
              context,
              website,
              smart = true,
              fromNewTab = false,
              activityNames = null,
              privacy = privacy,
              linkSource = linkSource,
              extras = extras,
              fromWebHead = true,
            )
          } catch (e: Exception) {
            token?.let(strategy::cancel)
            throw e
          }
          // An open tab of the page came forward: nothing started, so nothing is waited for.
          if (!started) token?.let(strategy::cancel)
        }
      }
    }
  }

  @TargetApi(Build.VERSION_CODES.LOLLIPOP)
  override fun openNewTab(context: Context, url: String, privacy: Privacy) {
    val newTabIntent = Intent(context, NewTabDialogActivity::class.java).apply {
      data = Uri.parse(url)
      addFlags(FLAG_ACTIVITY_NEW_TASK)
      addFlags(FLAG_ACTIVITY_NEW_DOCUMENT)
      addFlags(FLAG_ACTIVITY_MULTIPLE_TASK)
      // From an incognito page, or with full incognito on, what is typed there opens incognito.
      putPrivacy(resolve(privacy))
    }
    context.startActivity(newTabIntent)
  }

  override fun showTabsActivity() {
    application.startActivity(Intent(application, TabsActivity::class.java).apply {
      addFlags(FLAG_ACTIVITY_NEW_TASK)
    })
  }


  @SuppressLint("NewApi")
  @TargetApi(Build.VERSION_CODES.LOLLIPOP)
  override suspend fun getActiveTabs(): List<TabsManager.Tab> {
    return withContext(Dispatchers.IO) {
      try {
        val am = application.getSystemService(ACTIVITY_SERVICE) as ActivityManager
        (am.appTasks ?: emptyList<ActivityManager.AppTask>())
          .asSequence()
          .map(DocumentUtils::getTaskInfoFromTask)
          .filterNotNull()
          .filter { it.baseIntent.dataString != null && it.baseIntent.component != null }
          .map {
            val url = it.baseIntent.dataString!!

            @Suppress("RECEIVER_NULLABILITY_MISMATCH_BASED_ON_JAVA_ANNOTATIONS")
            val type = getTabType(it.baseIntent.component!!.className)
            val taskId = DocumentUtils.taskIdOf(it)
            // Read as the task search reads the mode: the mark, or a task made incognito by the setting.
            val incognito = it.baseIntent.isMarkedIncognito() || taskId in incognitoTasks
            TabsManager.Tab(url, type, taskId = taskId, incognito = incognito)
          }.filter { it.type != OTHER }
          .toMutableList()
      } catch (e: Exception) {
        Timber.e(e, "Error getting active tabs")
        emptyList()
      }
    }
  }

  @TargetApi(Build.VERSION_CODES.LOLLIPOP)
  override suspend fun closeAllTabs(): List<TabsManager.Tab> {
    return withContext(Dispatchers.IO) {
      val tabs = getActiveTabs()
      tabs.forEach { tab -> finishTab(application, tab) }
      tabs
    }
  }

  /**
   * The toolbar colour from the person's settings; the app colour comes from [linkSource], the app
   * this link came from, so a link opened inside Lynket never takes an earlier link's app colour.
   * An incognito link takes no site colour.
   */
  @ColorInt
  private fun customizedWebsiteColor(
    website: Website,
    linkSource: LinkSource,
    privacy: Privacy,
    @ColorInt siteColour: Int = siteColour(website, privacy),
  ): Int {
    if (preferences.isColoredToolbar()) {
      if (preferences.dynamicToolbar()) {
        var appColor = NO_COLOR

        if (preferences.dynamicToolbarOnApp()) {
          val lastApp = linkSource.filtered
          if (lastApp.isNotEmpty()) {
            appColor = appRepository.getPackageColorSync(lastApp)
          }
        }
        return when {
          appColor != NO_COLOR -> appColor
          siteColour != NO_COLOR -> siteColour
          else -> preferences.toolbarColor()
        }
      } else {
        return preferences.toolbarColor()
      }
    } else return getColor(application, R.color.primary)
  }


  /**
   * The site's own colour when the person's toolbar colour follows the site, else none. An
   * incognito link has none: its colour is neither looked up nor stored.
   */
  @ColorInt
  private fun siteColour(website: Website, privacy: Privacy): Int {
    if (privacy.isIncognito) return NO_COLOR
    if (!preferences.isColoredToolbar() || !preferences.dynamicToolbar() || !preferences.dynamicToolbarOnWeb()) return NO_COLOR
    return if (website.themeColor() != NO_COLOR) {
      website.themeColor()
    } else {
      websiteRepository.getWebsiteColorSync(website.url, privacy)
    }
  }

  private suspend fun doIncognitoAction(activity: Activity, url: String, linkSource: LinkSource) {
    openUrlInternal(activity, Website(url), fromApp = false, privacy = Privacy.Incognito, linkSource = linkSource)
    if (BuildConfig.DEBUG) {
      Handler(Looper.getMainLooper()).post {
        Toast.makeText(activity, "Incognito", Toast.LENGTH_SHORT).show()
      }
    }
  }

  /**
   * Performs the blacklist action which is opening the given url in user's secondary browser.
   */
  private fun doBlacklistAction(activity: Activity, safeIntent: SafeIntent) {
    // Perform a safe copy of this intent
    // A VIEW intent for the page, as a browser receives it. Without an action every activity of the
    // browser that takes the address matched, and Android showed a chooser of them.
    val intentCopy = Intent(Intent.ACTION_VIEW).apply {
      data = safeIntent.data
      addCategory(Intent.CATEGORY_BROWSABLE)
      safeIntent.unsafe.extras?.let {
        putExtras(it)
      }
    }
    val secondaryBrowser = preferences.secondaryBrowserPackage()
    if (secondaryBrowser == null) {
      showSecondaryBrowserHandlingError(
        activity,
        activity.getText(R.string.secondary_browser_not_error)
      )
      return
    }
    if (activity.packageManager.isPackageInstalled(secondaryBrowser)) {
      intentCopy.`package` = secondaryBrowser
      // When the browser has exactly one activity for it, name that activity.
      activity.packageManager.queryIntentActivities(intentCopy, 0).singleOrNull()?.activityInfo?.let {
        intentCopy.setClassName(it.packageName, it.name)
      }
      try {
        activity.startActivity(intentCopy)
        if (BuildConfig.DEBUG) {
          Toast.makeText(activity, "Blacklisted", Toast.LENGTH_SHORT).show()
        }
      } catch (e: Exception) {
        showSecondaryBrowserHandlingError(
          activity,
          activity.getText(R.string.secondary_browser_launch_error)
        )
      }
    } else {
      showSecondaryBrowserHandlingError(
        activity,
        activity.getText(R.string.secondary_browser_not_installed)
      )
    }
  }


  /**
   * Shows the error dialog for the blacklist errors over [activity], which stays open until the
   * dialog closes. Runs on the main thread (the blacklist action is called there).
   */
  private fun showSecondaryBrowserHandlingError(activity: Activity, message: CharSequence) {
    showSecondaryBrowserError(activity, message)
  }
}
