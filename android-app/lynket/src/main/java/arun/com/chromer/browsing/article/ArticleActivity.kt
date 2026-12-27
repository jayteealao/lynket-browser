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

package arun.com.chromer.browsing.article

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.AndroidUriHandler
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import arun.com.chromer.R
import arun.com.chromer.browsing.BrowsingActivity
import arun.com.chromer.browsing.menu.MenuDelegate
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.settings.Preferences
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.tabs.putPrivacy
import arun.com.chromer.ui.reader.ReaderDismissDirection
import arun.com.chromer.ui.reader.ReaderScreen
import arun.com.chromer.ui.theme.ChromerTheme
import arun.com.chromer.ui.theme.ThemeMode
import arun.com.chromer.ui.theme.themeSettings
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * The article reader. It keeps its class name, manifest entry and extras (tab detection, the
 * Article tile and the browsing tab fallback start it by name) and shows the one Compose reader.
 */
@AndroidEntryPoint
class ArticleActivity : BrowsingActivity() {
  private val viewModel: BrowsingArticleViewModel by viewModels()

  @Inject
  lateinit var tabsManager: TabsManager

  @Inject
  lateinit var menuDelegate: MenuDelegate

  /** Where a link in the article text goes: a web link opens in the reader's mode, a mail link in the mail app. */
  internal val readerLinks: UriHandler by lazy {
    ReaderLinkHandler(AndroidUriHandler(this)) { tabsManager.openUrl(this, Website(it), privacy = privacy) }
  }

  /** The website colour BrowsingActivity reports; it becomes the accent under the legacy rule. */
  private var websiteColour by mutableStateOf<Int?>(null)

  public override fun onCreate(savedInstanceState: Bundle?) {
    val themeMode = articleThemeMode(Preferences.get(this).articleTheme())
    val dark = when (themeMode) {
      ThemeMode.Light -> false
      ThemeMode.Dark, ThemeMode.Black -> true
      ThemeMode.Auto -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    val bars = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT) else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
    enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    super.onCreate(savedInstanceState)
    val url = intent?.dataString ?: return // BrowsingActivity already closed with a message.
    slideInFromTheBottom()

    viewModel.initTextSize(preferences.articleTextSizeIncrement())
    viewModel.load(url, privacy)
    val settings = preferences.themeSettings()
    val menuItems = menuDelegate.menuItems()
    val bottomBarItems = menuDelegate.bottomBarItems()

    setContent {
      ChromerTheme(themeMode = themeMode, useWallpaperColours = settings.useWallpaperColours, primaryColour = settings.primaryColour) {
        val state by viewModel.state.collectAsStateWithLifecycle()
        val increment by viewModel.textSizeIncrement.collectAsStateWithLifecycle()
        var saved by remember { mutableIntStateOf(preferences.articleTextSizeIncrement()) }
        val surface = MaterialTheme.colorScheme.surface
        val accent = websiteColour?.takeIf { canUseAsAccentColour(it, surface) }?.let(::Color) ?: MaterialTheme.colorScheme.primary
        CompositionLocalProvider(LocalUriHandler provides readerLinks) {
          ReaderScreen(
            state = state,
            menuItems = menuItems,
            bottomBarItems = bottomBarItems,
            textSizeIncrement = increment ?: saved,
            savedTextSizeIncrement = saved,
            accent = accent,
            onClose = ::finish,
            onDragClose = ::closeByDrag,
            onMenuItem = { menuDelegate.handleItemSelected(it.id) },
            onRetry = viewModel::retry,
            onOpenInBrowser = { openInBrowser(url) },
            onImage = ::openImage,
            onKeyword = ::searchKeyword,
            onTextSizeChange = viewModel::setTextSize,
            // The images of an incognito article stay out of the image disk cache.
            privacy = privacy,
            onSaveTextSize = { increment ->
              saved = increment
              // Saved off the main thread so the dialog closes without waiting for the disk.
              val repository = Preferences.entryPoint(this).userPreferencesRepository()
              lifecycleScope.launch {
                runCatching { repository.setValue(Preferences.ARTICLE_TEXT_SIZE, increment) }
                  .onFailure { Timber.e(it, "Text size could not be saved") }
              }
            },
            modifier = Modifier.semantics { testTagsAsResourceId = true },
          )
        }
      }
    }
  }

  /**
   * The reader rises from the bottom edge over the screen that opened it and leaves through the
   * same edge; the screen behind does not move. With system animations off, there is no slide.
   */
  private fun slideInFromTheBottom() {
    slidIn = true
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, R.anim.reader_slide_up, 0)
      overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, R.anim.reader_slide_down)
    } else {
      @Suppress("DEPRECATION") // sdlc-debt: the call API 34 replaced with overrideActivityTransition, kept for older Android; drop it with minSdk 34
      overridePendingTransition(R.anim.reader_slide_up, 0)
    }
  }

  /** True once the reader rose with the slide; a reader that closes before that leaves as the system does. */
  private var slidIn = false

  /** True when a pull up past the article's end closes the reader, so it leaves through the top edge. */
  private var leavesUpward = false

  /**
   * A drag past the article's edge closes the reader in the drag's direction: pulled up, it leaves
   * through the top edge; pulled down, it leaves through the bottom edge as Close and Back do.
   */
  internal fun closeByDrag(direction: ReaderDismissDirection) {
    if (direction == ReaderDismissDirection.Up) {
      leavesUpward = true
      if (slidIn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, R.anim.reader_leave_up)
      }
    }
    finish()
  }

  override fun finish() {
    super.finish()
    if (slidIn && Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      @Suppress("DEPRECATION") // sdlc-debt: the call API 34 replaced with overrideActivityTransition, kept for older Android; drop it with minSdk 34
      overridePendingTransition(0, if (leavesUpward) R.anim.reader_leave_up else R.anim.reader_slide_down)
    }
  }

  override fun onWebsiteLoaded(website: Website) {}

  override fun onToolbarColorSet(websiteThemeColor: Int) {
    websiteColour = websiteThemeColor
  }

  /** The page in a full browsing tab, as the legacy reader did after a failed extraction; it keeps the reader's mode. */
  internal fun openInBrowser(url: String) {
    tabsManager.openBrowsingTab(
      this,
      Website(url),
      smart = true,
      fromNewTab = false,
      activityNames = TabsManager.FULL_BROWSING_ACTIVITIES,
      privacy = privacy,
    )
    finish()
  }

  private fun openImage(imageUrl: String) {
    try {
      startActivity(
        Intent(this, ImageViewActivity::class.java).setData(Uri.parse(imageUrl)).putPrivacy(privacy)
      )
    } catch (e: Exception) {
      Timber.w(e, "Could not open the image viewer")
      Toast.makeText(this, R.string.unsupported_link, Toast.LENGTH_LONG).show()
    }
  }

  /** A keyword chip searches the keyword with the selected search provider (release 2.1.3), in the reader's mode. */
  internal fun searchKeyword(keyword: String) {
    lifecycleScope.launch {
      tabsManager.openUrl(this@ArticleActivity, Website(viewModel.searchUrl(keyword)), privacy = privacy)
    }
  }

  /**
   * With the website colour on, the colour is the accent (links, quotes and keyword chips) only
   * when it reads as text on the reader's [surface] as resolved for this theme: a contrast of at
   * least 4.5:1. Otherwise the theme's primary colour is used.
   */
  private fun canUseAsAccentColour(colour: Int, surface: Color): Boolean {
    if (!preferences.dynamiceToolbarEnabledAndWebEnabled()) return false
    return ColorUtils.calculateContrast(colour or OPAQUE, surface.toArgb() or OPAQUE) >= MIN_TEXT_CONTRAST
  }

  private companion object {
    const val OPAQUE = 0xFF shl 24
    const val MIN_TEXT_CONTRAST = 4.5
  }
}

/** The article theme setting (1 Dark, 2 Light, 3 Auto, 4 Black) as a theme mode; unknown codes are Auto. */
fun articleThemeMode(code: Int): ThemeMode = when (code) {
  Preferences.THEME_DARK -> ThemeMode.Dark
  Preferences.THEME_LIGHT -> ThemeMode.Light
  Preferences.THEME_BLACK -> ThemeMode.Black
  else -> ThemeMode.Auto
}
