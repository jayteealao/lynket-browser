/*
 * Lynket
 *
 * Copyright (C) 2019 Arunkumar
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package arun.com.chromer.tabs

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import arun.com.chromer.LynketRobolectricSuite
import arun.com.chromer.appdetect.LinkSource
import arun.com.chromer.browsing.amp.AmpResolverActivity
import arun.com.chromer.browsing.amp.openFoundAmpPage
import arun.com.chromer.browsing.article.ArticleActivity
import arun.com.chromer.browsing.backgroundloading.BackgroundLoadingStrategy
import arun.com.chromer.browsing.backgroundloading.BackgroundLoadingStrategyFactory
import arun.com.chromer.browsing.customtabs.CustomTabActivity
import arun.com.chromer.browsing.customtabs.CustomTabs
import arun.com.chromer.browsing.webview.WebViewActivity
import arun.com.chromer.bubbles.bubbleConversationId
import arun.com.chromer.bubbles.system.BubbleGate
import arun.com.chromer.bubbles.system.BubbleRefusal
import arun.com.chromer.bubbles.system.BubbleRefusedActivity
import arun.com.chromer.bubbles.webheads.WebHeadService
import arun.com.chromer.data.common.qualifiers.Disk
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.data.website.stores.WebsiteStore
import arun.com.chromer.MainActivity
import arun.com.chromer.settings.Preferences
import arun.com.chromer.shared.Constants
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.shared.Privacy
import arun.com.chromer.util.events.Event
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import arun.com.chromer.util.parser.RxParser
import arun.com.chromer.util.parser.extraction.ExtractedArticle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAppTask
import org.robolectric.shadows.ShadowApplication
import org.robolectric.shadows.ShadowSettings
import javax.inject.Inject


/**
 * Created by Arunkumar on 15-12-2017.
 */
@HiltAndroidTest
class DefaultTabsManagerTest : LynketRobolectricSuite() {
  @Inject
  lateinit var tabs: TabsManager

  @BindValue
  @JvmField
  val bubbleGate: BubbleGate = mockk(relaxed = true)

  @BindValue
  @JvmField
  val backgroundLoading: BackgroundLoadingStrategyFactory = mockk(relaxed = true)

  private val webViewLoading: BackgroundLoadingStrategy = mockk(relaxed = true)
  private val customTabLoading: BackgroundLoadingStrategy = mockk(relaxed = true)
  private val articleLoading: BackgroundLoadingStrategy = mockk(relaxed = true)

  private val url = "https://www.example.com"

  private val notificationManager: NotificationManager
    get() = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

  @Before
  fun allowBubbles() {
    ShadowSettings.setCanDrawOverlays(true)
    every { bubbleGate.refusal(any()) } returns null
    every { backgroundLoading[WEB_VIEW] } returns webViewLoading
    every { backgroundLoading[CUSTOM_TAB] } returns customTabLoading
    every { backgroundLoading[ARTICLE] } returns articleLoading
  }

  @Test
  fun testInject() {
    assert(::tabs.isInitialized)
  }

  @Test
  @Ignore("Has issues causing timeout on CI")
  fun testHomeActivityClearedOnExternalIntent() {
    clearPreferences()
    preferences.mergeTabs(false)
    preferences.browsingMode(BrowsingMode.SlideOver)

    val homeActivity = Robolectric.buildActivity(MainActivity::class.java).create().get()

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)
    assert(homeActivity.isFinishing)
  }

  @Ignore("Needs to be adapted to support Android 10 bubbles")
  @Test
  fun testFromWebheadsDoesNotLaunchNewWebHead() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.WebHeads)
    val shadowApp = shadowOf(application)

    assertWebHeadServiceLaunched(shadowApp)

    tabs.openUrl(application, Website(url), fromApp = false, fromWebHeads = true, privacy = Privacy.Normal)
    assert(shadowApp.nextStartedService == null)
  }

  @Test
  fun testAmpResolverOpened() {
    clearPreferences()
    preferences.ampMode(true)

    val shadowApp = shadowOf(application)
    tabs.openUrl(application, Website(url), fromApp = false, fromWebHeads = false, privacy = Privacy.Normal)
    assert(
      awaitNextStartedActivity(shadowApp).component == Intent(
        application,
        AmpResolverActivity::class.java
      ).component
    )
  }

  @Inject
  @Disk
  lateinit var websiteCache: WebsiteStore

  @Inject
  lateinit var incognitoTasks: IncognitoTasks

  /** Toolbar colour follows the website, and the site's colour is stored, so a lookup would find it. */
  private fun siteColourStored() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    runBlocking {
      userPreferencesRepository.setValues(
        mapOf(
          Preferences.TOOLBAR_COLOR_PREF to true,
          Preferences.DYNAMIC_COLOR to true,
          Preferences.DYNAMIC_COLOR_WEB to true,
          Preferences.DYNAMIC_COLOR_APP to false,
        )
      )
      websiteCache.saveWebsiteColor("www.example.com", STORED_SITE_COLOUR)
    }
  }

  private fun Intent.toolbarColour() = getIntExtra(Constants.EXTRA_KEY_TOOLBAR_COLOR, 0)

  /** Toolbar colour follows the website, no colour is stored, and the page reads with a theme colour. */
  private fun siteColourMiss(block: () -> Unit) {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    runBlocking {
      userPreferencesRepository.setValues(
        mapOf(
          Preferences.TOOLBAR_COLOR_PREF to true,
          Preferences.DYNAMIC_COLOR to true,
          Preferences.DYNAMIC_COLOR_WEB to true,
          Preferences.DYNAMIC_COLOR_APP to false,
        )
      )
    }
    mockkObject(RxParser)
    try {
      coEvery { RxParser.parseUrl(any()) } answers {
        val address = firstArg<String>()
        androidx.core.util.Pair<String, ExtractedArticle?>(address, ExtractedArticle(address).apply { title = "Coloured page"; themeColor = "#0B6E4F" })
      }
      block()
    } finally {
      unmockkObject(RxParser)
    }
  }

  @Test
  fun aNormalTabOnAColourMissFetchesThePageAndStoresItsColour() = siteColourMiss {
    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)
    awaitNextStartedActivity(shadowOf(application))

    val deadline = System.currentTimeMillis() + 5_000
    while (runBlocking { websiteCache.getWebsiteColor(url).color } == Constants.NO_COLOR && System.currentTimeMillis() < deadline) {
      Thread.sleep(20)
    }
    assertThat(runBlocking { websiteCache.getWebsiteColor(url).color }).isEqualTo(STORED_SITE_COLOUR)
    assertThat(runBlocking { websiteCache.getWebsite(url).first() }).isNotNull()
    coVerify(atLeast = 1) { RxParser.parseUrl(url) }
  }

  @Test
  fun anIncognitoTabOnAColourMissFetchesNothingAndStoresNothing() = siteColourMiss {
    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Incognito)
    awaitNextStartedActivity(shadowOf(application))
    preferences.fullIncognitoMode(true)
    tabs.openUrl(application, Website("https://other.example/"), fromApp = false, privacy = Privacy.Normal)
    awaitNextStartedActivity(shadowOf(application))
    Thread.sleep(500)

    coVerify(exactly = 0) { RxParser.parseUrl(any()) }
    assertThat(runBlocking { websiteCache.getWebsiteColor(url).color }).isEqualTo(Constants.NO_COLOR)
    assertThat(runBlocking { websiteCache.getWebsite(url).first() }).isNull()
  }

  @Test
  fun aNormalTabTakesTheStoredSiteColour() {
    siteColourStored()

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    assertThat(awaitNextStartedActivity(shadowOf(application)).toolbarColour()).isEqualTo(STORED_SITE_COLOUR)
  }

  @Test
  fun anIncognitoTabLooksUpNoSiteColour() {
    siteColourStored()

    tabs.openUrl(application, Website(url).apply { themeColor = "#0B6E4F" }, fromApp = false, privacy = Privacy.Incognito)

    assertThat(awaitNextStartedActivity(shadowOf(application)).toolbarColour()).isEqualTo(preferences.toolbarColor())
  }

  @Test
  fun anIncognitoArticleLooksUpNoSiteColour() {
    siteColourStored()
    preferences.articleMode(true)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Incognito)

    val started = awaitNextStartedActivity(shadowOf(application))
    assertThat(started.component?.className).isEqualTo(ArticleActivity::class.java.name)
    assertThat(started.toolbarColour()).isEqualTo(preferences.toolbarColor())
  }

  @Test
  fun aTabWhileIncognitoIsOnLooksUpNoSiteColour() {
    siteColourStored()
    preferences.fullIncognitoMode(true)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    assertThat(awaitNextStartedActivity(shadowOf(application)).toolbarColour()).isEqualTo(preferences.toolbarColor())
  }

  @Test
  fun theAmpLookupCarriesTheAppTheLinkCameFrom() {
    clearPreferences()
    preferences.ampMode(true)

    val shadowApp = shadowOf(application)
    tabs.openUrl(
      application,
      Website(url),
      fromApp = false,
      linkSource = LinkSource(nonFiltered = "com.example.chat", filtered = "com.example.chat"),
      privacy = Privacy.Normal,
    )
    val started = awaitNextStartedActivity(shadowApp)
    assert(started.component == Intent(application, AmpResolverActivity::class.java).component)
    assert(started.getStringExtra(Constants.EXTRA_KEY_LINK_SOURCE_APP) == "com.example.chat")
  }

  /** Web heads mode with aggressive loading: the link opens in a head and its page loads behind it. */
  private fun webHeadsWithAggressiveLoading(webView: Boolean) {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.WebHeads)
    preferences.aggressiveLoading(true)
    preferences.mergeTabs(true)
    preferences.useWebView(webView)
  }

  @Test
  fun webHeadsModeWithAggressiveLoadingOpensAHeadAndLoadsThePageInAWebViewTab() {
    webHeadsWithAggressiveLoading(webView = true)
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    val service = awaitNextStartedService(shadowApp)
    assertThat(service.component?.className).isEqualTo(WebHeadService::class.java.name)
    assertThat(service.dataString).isEqualTo(url)
    val tab = awaitNextStartedActivity(shadowApp)
    assertThat(tab.component?.className).isEqualTo(WebViewActivity::class.java.name)
    assertThat(tab.dataString).isEqualTo(url)
    assertThat(shadowApp.nextStartedActivity).isNull()
    verify(exactly = 1) { webViewLoading.prepare(url, privacy = any()) }
    verify(exactly = 0) { customTabLoading.prepare(any(), privacy = any()) }
  }

  @Test
  fun articleModeWithAggressiveLoadingReadsANormalArticleAhead() {
    webHeadsWithAggressiveLoading(webView = true)
    preferences.articleMode(true)
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    awaitNextStartedService(shadowApp)
    verify(exactly = 1) { articleLoading.prepare(url, privacy = any()) }
  }

  @Test
  fun articleModeWithAggressiveLoadingNeverReadsAnIncognitoArticleAhead() {
    webHeadsWithAggressiveLoading(webView = true)
    preferences.articleMode(true)
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Incognito)
    awaitNextStartedService(shadowApp)
    preferences.fullIncognitoMode(true)
    tabs.openUrl(application, Website("https://other.example/"), fromApp = false, privacy = Privacy.Normal)
    awaitNextStartedService(shadowApp)

    verify(exactly = 0) { articleLoading.prepare(any(), privacy = any()) }
  }

  @Test
  fun webHeadsModeWithAggressiveLoadingLoadsThePageInACustomTab() {
    webHeadsWithAggressiveLoading(webView = false)
    mockkObject(CustomTabs.Companion)
    every { CustomTabs.getCustomTabSupportingPackages(any()) } returns listOf("com.android.chrome")
    try {
      val shadowApp = shadowOf(application)

      tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

      assertThat(awaitNextStartedService(shadowApp).component?.className).isEqualTo(WebHeadService::class.java.name)
      val tab = awaitNextStartedActivity(shadowApp)
      assertThat(tab.component?.className).isEqualTo(CustomTabActivity::class.java.name)
      assertThat(tab.dataString).isEqualTo(url)
      verify(exactly = 1) { customTabLoading.prepare(url, privacy = any()) }
      verify(exactly = 0) { webViewLoading.prepare(any(), privacy = any()) }
    } finally {
      unmockkObject(CustomTabs.Companion)
    }
  }

  /** A browser that opens ephemeral tabs, so only the web head rule keeps the web view. */
  private fun withAnEphemeralProvider(block: () -> Unit) {
    mockkObject(CustomTabs.Companion)
    every { CustomTabs.getCustomTabSupportingPackages(any()) } returns listOf("com.android.chrome")
    every { CustomTabs.customTabPackage(any()) } returns "com.android.chrome"
    every { CustomTabs.customTabPackageAmong(any(), any()) } returns "com.android.chrome"
    every { CustomTabs.isEphemeralSupported(any(), any()) } returns true
    try {
      block()
    } finally {
      unmockkObject(CustomTabs.Companion)
    }
  }

  @Test
  fun anIncognitoLinkAWebHeadOpensKeepsTheWebView() = withAnEphemeralProvider {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.WebHeads)
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, fromWebHeads = true, privacy = Privacy.Incognito)

    val tab = awaitNextStartedActivity(shadowApp)
    assertThat(tab.component?.className).isEqualTo(WebViewActivity::class.java.name)
    assertThat(tab.getBooleanExtra(Constants.EXTRA_KEY_INCOGNITO, false)).isTrue()
  }

  @Test
  fun anIncognitoWebHeadWithAggressiveLoadingLoadsItsPageInTheWebView() = withAnEphemeralProvider {
    webHeadsWithAggressiveLoading(webView = false)
    preferences.fullIncognitoMode(true)
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    assertThat(awaitNextStartedService(shadowApp).component?.className).isEqualTo(WebHeadService::class.java.name)
    val tab = awaitNextStartedActivity(shadowApp)
    assertThat(tab.component?.className).isEqualTo(WebViewActivity::class.java.name)
    assertThat(tab.getBooleanExtra(Constants.EXTRA_KEY_INCOGNITO, false)).isTrue()
    verify(exactly = 1) { webViewLoading.prepare(url, privacy = any()) }
    verify(exactly = 0) { customTabLoading.prepare(any(), privacy = any()) }
  }

  @Test
  fun anIncognitoLinkWhoseWebHeadCannotShowOpensAnEphemeralCustomTab() = withAnEphemeralProvider {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.WebHeads)
    ShadowSettings.setCanDrawOverlays(false)
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Incognito)

    val tab = awaitNextStartedActivity(shadowApp)
    assertThat(tab.component?.className).isEqualTo(CustomTabActivity::class.java.name)
    assertThat(tab.getBooleanExtra(Constants.EXTRA_KEY_INCOGNITO, false)).isTrue()
    assertThat(shadowApp.nextStartedService).isNull()
  }

  @Test
  fun minimizingInWebHeadsModeOpensAHeadAndLoadsNothingInTheBackground() {
    webHeadsWithAggressiveLoading(webView = true)
    val shadowApp = shadowOf(application)

    tabs.minimizeTabByUrl(url, WebViewActivity::class.java.name, privacy = Privacy.Normal)

    val service = shadowApp.nextStartedService
    assertThat(service?.component?.className).isEqualTo(WebHeadService::class.java.name)
    assertThat(service?.dataString).isEqualTo(url)
    assertThat(shadowApp.nextStartedActivity).isNull()
    verify(exactly = 0) { backgroundLoading[any()] }
  }

  @Test
  fun nativeBubbleModeOpensALinkInABubbleAndStartsNoWebHead() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.NativeBubbles)
    preferences.aggressiveLoading(true)
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    awaitBubbleNotification()
    assertThat(shadowApp.nextStartedService).isNull()
    assertThat(shadowApp.nextStartedActivity).isNull()
    verify(exactly = 0) { backgroundLoading[any()] }
  }

  @Test
  fun nativeBubbleModeMinimizesATabToABubbleAndStartsNoWebHead() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.NativeBubbles)
    preferences.aggressiveLoading(true)
    val shadowApp = shadowOf(application)

    tabs.minimizeTabByUrl(url, CustomTabActivity::class.java.name, privacy = Privacy.Normal)

    awaitBubbleNotification()
    assertThat(shadowApp.nextStartedService).isNull()
    assertThat(shadowApp.nextStartedActivity).isNull()
    verify(exactly = 0) { backgroundLoading[any()] }
  }

  @Test
  fun nativeBubbleModeOpensATabWhenTheBubbleRefusesAfterTheFirstCheck() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.NativeBubbles)
    preferences.aggressiveLoading(true)
    preferences.useWebView(true)
    every { bubbleGate.refusal(any()) } returnsMany listOf(null, BubbleRefusal.BUBBLES_OFF)
    val shadowApp = shadowOf(application)

    tabs.openWebHeads(application, Website(url), privacy = Privacy.Normal)

    val tab = shadowApp.nextStartedActivity
    assertThat(tab.component?.className).isEqualTo(WebViewActivity::class.java.name)
    assertThat(tab.dataString).isEqualTo(url)
    assertThat(BubbleRefusedActivity.refusalOf(tab)).isNull()
    assertThat(shadowApp.nextStartedActivity).isNull()
    assertThat(shadowApp.nextStartedService).isNull()
    assertThat(shadowOf(notificationManager).allNotifications).isEmpty()
    verify(exactly = 0) { backgroundLoading[any()] }
  }

  @Test
  fun slideOverModeMinimizesToAWebHeadWhenThatIsTheChosenMinimize() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    runBlocking {
      userPreferencesRepository.setValue(
        Preferences.MINIMIZE_BEHAVIOR_PREFERENCE,
        Preferences.MINIMIZE_BEHAVIOR_PREFERENCE_KEY,
      )
    }
    val shadowApp = shadowOf(application)

    tabs.minimizeTabByUrl(url, CustomTabActivity::class.java.name, privacy = Privacy.Normal)

    val service = shadowApp.nextStartedService
    assertThat(service?.component?.className).isEqualTo(WebHeadService::class.java.name)
    assertThat(service?.dataString).isEqualTo(url)
    verify(exactly = 0) { bubbleGate.refusal(any()) }
  }

  @Test
  fun slideOverModeMinimizesToNothingWithoutThatChoice() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    val shadowApp = shadowOf(application)

    tabs.minimizeTabByUrl(url, CustomTabActivity::class.java.name, privacy = Privacy.Normal)

    shadowOf(Looper.getMainLooper()).idle()
    assertThat(shadowApp.nextStartedService).isNull()
    assertThat(shadowApp.nextStartedActivity).isNull()
  }

  @Test
  fun slideOverModeOpensALinkInATabAndNoBubble() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.useWebView(true)
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    val tab = awaitNextStartedActivity(shadowApp)
    assertThat(tab.component?.className).isEqualTo(WebViewActivity::class.java.name)
    assertThat(shadowApp.nextStartedService).isNull()
    assertThat(shadowOf(notificationManager).allNotifications).isEmpty()
    verify(exactly = 0) { bubbleGate.refusal(any()) }
  }

  @Test
  fun webHeadsModeMinimizesToAWebHead() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.WebHeads)
    val shadowApp = shadowOf(application)

    tabs.minimizeTabByUrl(url, CustomTabActivity::class.java.name, privacy = Privacy.Normal)

    val service = shadowApp.nextStartedService
    assertThat(service?.component?.className).isEqualTo(WebHeadService::class.java.name)
    assertThat(service?.dataString).isEqualTo(url)
  }

  /**
   * App tasks of browsing pages, each as (task id, address, activity class); [incognito] names the
   * incognito ones (the extra, as an intent made before the category was written), [restored] the
   * incognito ones restored after a reboot (only the category: Android drops a task's extras).
   */
  private fun appTasks(
    vararg tasks: Triple<Int, String, Class<*>>,
    incognito: Set<Int> = emptySet(),
    restored: Set<Int> = emptySet(),
  ): List<ActivityManager.AppTask> {
    val appTasks = tasks.map { (id, address, activity) ->
      ShadowAppTask.newInstance().also { task ->
        shadowOf(task).setTaskInfo(
          ActivityManager.RecentTaskInfo().apply {
            taskId = id
            baseIntent = Intent(application, activity).setData(Uri.parse(address)).apply {
              if (id in incognito) putExtra(Constants.EXTRA_KEY_INCOGNITO, true)
              if (id in restored) addCategory(CATEGORY_INCOGNITO)
            }
          }
        )
      }
    }
    shadowOf(application.getSystemService(ActivityManager::class.java)).setAppTasks(appTasks)
    return appTasks
  }

  @Test
  fun twoTasksOfOneAddressAreTwoTabsAndEachActsOnItsOwnTask() {
    val (first, second) = appTasks(
      Triple(11, url, CustomTabActivity::class.java),
      Triple(12, url, CustomTabActivity::class.java),
    )
    val active = runBlocking { tabs.getActiveTabs() }
    assertThat(active.map { it.taskId }).containsExactly(11, 12).inOrder()
    assertThat(active.map { it.url }).containsExactly(url, url)

    assertThat(tabs.reOrderTab(application, active[1])).isTrue()
    assertThat(shadowOf(second).hasMovedToFront()).isTrue()
    assertThat(shadowOf(first).hasMovedToFront()).isFalse()

    assertThat(tabs.finishTab(application, active[1])).isTrue()
    assertThat(shadowOf(second).isFinishedAndRemoved).isTrue()
    assertThat(shadowOf(first).isFinishedAndRemoved).isFalse()
  }

  @Test
  fun anActiveTabSaysWhetherItIsIncognito() {
    appTasks(
      Triple(11, url, CustomTabActivity::class.java),
      Triple(12, url, WebViewActivity::class.java),
      Triple(13, url, WebViewActivity::class.java),
      restored = setOf(12),
    )
    incognitoTasks.add(13)

    val active = runBlocking { tabs.getActiveTabs() }.associateBy { it.taskId }

    assertThat(active.getValue(11).incognito).isFalse()
    assertThat(active.getValue(12).incognito).isTrue()
    assertThat(active.getValue(13).incognito).isTrue()
  }

  @Test
  fun aTabWhoseTaskIsGoneActsOnNothing() {
    val (only) = appTasks(Triple(11, url, CustomTabActivity::class.java))
    val gone = TabsManager.Tab(url, CUSTOM_TAB, taskId = 99)
    assertThat(tabs.reOrderTab(application, gone)).isFalse()
    assertThat(tabs.finishTab(application, gone)).isFalse()
    assertThat(shadowOf(only).hasMovedToFront()).isFalse()
    assertThat(shadowOf(only).isFinishedAndRemoved).isFalse()
  }

  @Test
  fun anAmpPageFoundAgainBringsItsOpenTabForwardAndStartsNoActivity() {
    clearPreferences()
    val amp = "https://www.example.com/amp/"
    val (open) = appTasks(Triple(21, amp, CustomTabActivity::class.java))
    val shadowApp = shadowOf(application)
    shadowApp.clearNextStartedActivities()

    openFoundAmpPage(application, tabs, Website(url).apply { ampUrl = amp }, privacy = Privacy.Normal, linkSource = LinkSource.NONE)
    shadowOf(Looper.getMainLooper()).idle()

    assertThat(shadowOf(open).hasMovedToFront()).isTrue()
    assertThat(shadowApp.nextStartedActivity).isNull()
  }

  @Test
  fun closeAllTabsClosesBothTasksOfOneAddress() {
    val (first, second) = appTasks(
      Triple(11, url, CustomTabActivity::class.java),
      Triple(12, url, CustomTabActivity::class.java),
    )
    runBlocking { tabs.closeAllTabs() }
    assertThat(shadowOf(first).isFinishedAndRemoved).isTrue()
    assertThat(shadowOf(second).isFinishedAndRemoved).isTrue()
  }

  @Test
  fun anIncognitoAmpPageDoesNotBringANormalTabForward() {
    clearPreferences()
    val amp = "https://www.example.com/amp/"
    val (normal) = appTasks(Triple(21, amp, CustomTabActivity::class.java))
    val shadowApp = shadowOf(application)
    shadowApp.clearNextStartedActivities()

    openFoundAmpPage(application, tabs, Website(url).apply { ampUrl = amp }, privacy = Privacy.Incognito, linkSource = LinkSource.NONE)
    shadowOf(Looper.getMainLooper()).idle()

    assertThat(shadowOf(normal).hasMovedToFront()).isFalse()
    val started = shadowApp.nextStartedActivity
    assertThat(started?.dataString).isEqualTo(amp)
    assertThat(started?.getBooleanExtra(Constants.EXTRA_KEY_INCOGNITO, false)).isTrue()
  }

  @Test
  fun aNormalAmpPageDoesNotBringAnIncognitoTabForward() {
    clearPreferences()
    val amp = "https://www.example.com/amp/"
    val (incognitoTab) = appTasks(Triple(21, amp, CustomTabActivity::class.java), incognito = setOf(21))
    val shadowApp = shadowOf(application)
    shadowApp.clearNextStartedActivities()

    openFoundAmpPage(application, tabs, Website(url).apply { ampUrl = amp }, privacy = Privacy.Normal, linkSource = LinkSource.NONE)
    shadowOf(Looper.getMainLooper()).idle()

    assertThat(shadowOf(incognitoTab).hasMovedToFront()).isFalse()
    val started = shadowApp.nextStartedActivity
    assertThat(started?.dataString).isEqualTo(amp)
    assertThat(started?.hasExtra(Constants.EXTRA_KEY_INCOGNITO)).isFalse()
  }

  @Test
  fun anIncognitoAmpPageFoundAgainBringsItsIncognitoTabForward() {
    clearPreferences()
    val amp = "https://www.example.com/amp/"
    val (incognitoTab) = appTasks(Triple(21, amp, CustomTabActivity::class.java), incognito = setOf(21))
    val shadowApp = shadowOf(application)
    shadowApp.clearNextStartedActivities()

    openFoundAmpPage(application, tabs, Website(url).apply { ampUrl = amp }, privacy = Privacy.Incognito, linkSource = LinkSource.NONE)
    shadowOf(Looper.getMainLooper()).idle()

    assertThat(shadowOf(incognitoTab).hasMovedToFront()).isTrue()
    assertThat(shadowApp.nextStartedActivity).isNull()
  }

  /** Incognito turned on the way the tile does it: only the full incognito setting, History left as it is. */
  private fun incognitoFromTheTile() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.fullIncognitoMode(true)
  }

  @Test
  fun withIncognitoFromTheTileALinkInArticleModeOpensAnIncognitoArticle() {
    incognitoFromTheTile()
    preferences.articleMode(true)
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    val started = awaitNextStartedActivity(shadowApp)
    assertThat(started.component?.className).isEqualTo(ArticleActivity::class.java.name)
    assertThat(started.getBooleanExtra(Constants.EXTRA_KEY_INCOGNITO, false)).isTrue()
  }

  @Test
  fun withIncognitoFromTheTileALinkInAmpModeOpensAnIncognitoAmpLookup() {
    incognitoFromTheTile()
    preferences.ampMode(true)
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    val started = awaitNextStartedActivity(shadowApp)
    assertThat(started.component?.className).isEqualTo(AmpResolverActivity::class.java.name)
    assertThat(started.getBooleanExtra(Constants.EXTRA_KEY_INCOGNITO, false)).isTrue()
  }

  @Test
  fun withIncognitoFromTheTileAnArticleOpenedWithoutTheFlagIsIncognito() {
    incognitoFromTheTile()
    val shadowApp = shadowOf(application)
    shadowApp.clearNextStartedActivities()

    tabs.openArticle(application, Website(url), privacy = Privacy.Normal)

    val started = shadowApp.nextStartedActivity
    assertThat(started?.component?.className).isEqualTo(ArticleActivity::class.java.name)
    assertThat(started?.getBooleanExtra(Constants.EXTRA_KEY_INCOGNITO, false)).isTrue()
  }

  /** Slide over, a tab in the web view, no setting that makes every link incognito. */
  private fun tabsInSlideOver() {
    clearPreferences()
    preferences.browsingMode(BrowsingMode.SlideOver)
    preferences.useWebView(true)
    shadowOf(application).clearNextStartedActivities()
  }

  /** The tab openUrl() starts, or null when none starts within [timeoutMs]. */
  private fun startedWithin(shadowApp: ShadowApplication, timeoutMs: Long = 1_500): Intent? = try {
    awaitNextStartedActivity(shadowApp, timeoutMs)
  } catch (e: AssertionError) {
    null
  }

  @Test
  fun anIncognitoLinkDoesNotBringTheNormalTabOfItsPageForward() {
    tabsInSlideOver()
    val (normal) = appTasks(Triple(31, url, CustomTabActivity::class.java))
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Incognito)

    val started = startedWithin(shadowApp)
    assertThat(started?.dataString).isEqualTo(url)
    assertThat(started?.isMarkedIncognito()).isTrue()
    assertThat(started?.hasCategory(CATEGORY_INCOGNITO)).isTrue()
    assertThat(shadowOf(normal).hasMovedToFront()).isFalse()
  }

  @Test
  fun aNormalLinkDoesNotBringTheIncognitoTabOfItsPageForward() {
    tabsInSlideOver()
    val (incognitoTab) = appTasks(Triple(31, url, CustomTabActivity::class.java), incognito = setOf(31))
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)

    val started = startedWithin(shadowApp)
    assertThat(started?.dataString).isEqualTo(url)
    assertThat(started?.isMarkedIncognito()).isFalse()
    assertThat(shadowOf(incognitoTab).hasMovedToFront()).isFalse()
  }

  @Test
  fun anIncognitoTabRestoredAfterARebootIsReusedOnlyForAnIncognitoLink() {
    tabsInSlideOver()
    val (restoredTab) = appTasks(Triple(31, url, CustomTabActivity::class.java), restored = setOf(31))
    val shadowApp = shadowOf(application)

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Normal)
    val normalOpen = startedWithin(shadowApp)
    assertThat(normalOpen?.dataString).isEqualTo(url)
    assertThat(normalOpen?.isMarkedIncognito()).isFalse()
    assertThat(shadowOf(restoredTab).hasMovedToFront()).isFalse()

    tabs.openUrl(application, Website(url), fromApp = false, privacy = Privacy.Incognito)
    assertThat(startedWithin(shadowApp)).isNull()
    assertThat(shadowOf(restoredTab).hasMovedToFront()).isTrue()
  }

  @Test
  fun anIncognitoArticleDoesNotBringTheNormalArticleOfItsPageForward() {
    tabsInSlideOver()
    val (normal) = appTasks(Triple(41, url, ArticleActivity::class.java))
    val shadowApp = shadowOf(application)

    tabs.openArticle(application, Website(url), privacy = Privacy.Incognito)

    val started = shadowApp.nextStartedActivity
    assertThat(started?.component?.className).isEqualTo(ArticleActivity::class.java.name)
    assertThat(started?.isMarkedIncognito()).isTrue()
    assertThat(started?.hasCategory(CATEGORY_INCOGNITO)).isTrue()
    assertThat(shadowOf(normal).hasMovedToFront()).isFalse()
  }

  @Test
  fun aNormalArticleDoesNotBringTheIncognitoArticleOfItsPageForward() {
    tabsInSlideOver()
    val (incognitoTab) = appTasks(Triple(41, url, ArticleActivity::class.java), incognito = setOf(41))
    val shadowApp = shadowOf(application)

    tabs.openArticle(application, Website(url), privacy = Privacy.Normal)

    val started = shadowApp.nextStartedActivity
    assertThat(started?.component?.className).isEqualTo(ArticleActivity::class.java.name)
    assertThat(started?.isMarkedIncognito()).isFalse()
    assertThat(shadowOf(incognitoTab).hasMovedToFront()).isFalse()
  }

  @Test
  fun anIncognitoArticleRestoredAfterARebootIsReusedOnlyForAnIncognitoArticle() {
    tabsInSlideOver()
    val (restoredTab) = appTasks(Triple(41, url, ArticleActivity::class.java), restored = setOf(41))
    val shadowApp = shadowOf(application)

    tabs.openArticle(application, Website(url), privacy = Privacy.Normal)
    assertThat(shadowApp.nextStartedActivity?.isMarkedIncognito()).isFalse()
    assertThat(shadowOf(restoredTab).hasMovedToFront()).isFalse()

    tabs.openArticle(application, Website(url), privacy = Privacy.Incognito)
    assertThat(shadowApp.nextStartedActivity).isNull()
    assertThat(shadowOf(restoredTab).hasMovedToFront()).isTrue()
  }

  @Test
  fun withANormalAndAnIncognitoTabOfOnePageMinimizeActsOnlyOnTheTabThatAsked() {
    clearPreferences()
    val page = "http://127.0.0.1/article.html"
    fun reader(incognito: Boolean) = Robolectric.buildActivity(
      ArticleActivity::class.java,
      Intent(application, ArticleActivity::class.java).setData(Uri.parse(page)).apply { if (incognito) markIncognito() },
    ).create().get()
    val normal = reader(incognito = false)
    val incognitoTab = reader(incognito = true)

    val fromIncognito = Event.TabEvent.Minimized(page, ARTICLE, incognito = true)
    assertThat(incognitoTab.minimizes(fromIncognito)).isTrue()
    assertThat(normal.minimizes(fromIncognito)).isFalse()

    val fromNormal = Event.TabEvent.Minimized(page, ARTICLE, incognito = false)
    assertThat(normal.minimizes(fromNormal)).isTrue()
    assertThat(incognitoTab.minimizes(fromNormal)).isFalse()
  }

  /** openUrl() starts the service from a background coroutine, so wait for it (bounded). */
  private fun awaitNextStartedService(shadowApp: ShadowApplication, timeoutMs: Long = 5_000): Intent {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      shadowApp.nextStartedService?.let { return it }
      Thread.sleep(10)
    }
    throw AssertionError("No service started within $timeoutMs ms")
  }

  /** The bubble posts on a background thread after the link opens. */
  private fun awaitBubbleNotification() {
    repeat(300) {
      shadowOf(Looper.getMainLooper()).idle()
      if (shadowOf(notificationManager).allNotifications.any { it.shortcutId == bubbleConversationId(url) }) return
      Thread.sleep(10)
    }
    error("No bubble notification was posted")
  }

  /** openUrl() starts the activity from a background coroutine, so wait for it (bounded). */
  private fun awaitNextStartedActivity(shadowApp: ShadowApplication, timeoutMs: Long = 5_000): Intent {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      shadowApp.nextStartedActivity?.let { return it }
      Thread.sleep(10)
    }
    throw AssertionError("No activity started within $timeoutMs ms")
  }

  private fun assertWebHeadServiceLaunched(shadowApp: ShadowApplication) {
    tabs.openUrl(application, Website(url), fromApp = false, fromWebHeads = false, privacy = Privacy.Normal)
    assert(
      shadowApp.peekNextStartedService().component == Intent(
        application,
        WebHeadService::class.java
      ).component
    )
    assert(shadowApp.nextStartedService.dataString == url)
  }

  private companion object {
    const val STORED_SITE_COLOUR = 0xFF0B6E4F.toInt()
  }
}
