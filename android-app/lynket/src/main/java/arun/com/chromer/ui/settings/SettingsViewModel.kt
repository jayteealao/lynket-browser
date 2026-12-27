/*
 *  Lynket
 *
 *  Copyright (C) 2025 Arunkumar
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */

package arun.com.chromer.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import arun.com.chromer.bubbles.system.BubbleGate
import arun.com.chromer.bubbles.system.BubbleSetting
import arun.com.chromer.data.preferences.BrowsingMode
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.settings.Preferences
import arun.com.chromer.shared.Privacy
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.util.Utils
import arun.com.chromer.util.events.Event
import arun.com.chromer.util.events.EventBus
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/** Names of the apps the browsing options rows show; null when not set. */
data class AppLabels(
  val providerPackage: String? = null,
  val providerName: String? = null,
  val secondaryPackage: String? = null,
  val secondaryName: String? = null,
  val favSharePackage: String? = null,
  val favShareName: String? = null,
)

/**
 * The one view model of the settings root, browsing mode, look and feel and browsing options
 * screens. It reads every value from the settings store, writes each change through
 * [SettingsRules] in one store edit, and queues the dialogs the rules ask for.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
  @ApplicationContext private val context: Context,
  private val repository: UserPreferencesRepository,
  private val preferences: Preferences,
  private val tabsManager: TabsManager,
  private val eventBus: EventBus,
  private val bubbleGate: BubbleGate,
) : ViewModel() {

  val values: StateFlow<SettingsValues> = repository.snapshot
    .filterNotNull()
    .map { SettingsValues.from(it, context) }
    .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsValues.from(repository.current(), context))

  /** The dialogs to show, first one on screen. */
  val dialogs: StateFlow<List<SettingsDialog>>
    field = MutableStateFlow<List<SettingsDialog>>(emptyList())

  /** One item each time a change could not be stored (a full disk, a broken file); the screen tells the person. */
  val writeFailures: SharedFlow<Unit>
    field = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

  /** The app names of the browsing options rows; null until the first read, which starts at once. */
  val appLabels: StateFlow<AppLabels?>
    field = MutableStateFlow<AppLabels?>(null)

  init {
    viewModelScope.launch { loadAppLabels() }
  }

  /** The app's bubble setting in Android, read again by [refreshBubbleSetting]. */
  val bubbleSetting: StateFlow<BubbleSetting>
    field = MutableStateFlow(bubbleGate.setting())

  /** Reads the bubble setting again, for example after the person returns from Android settings. */
  fun refreshBubbleSetting() {
    bubbleSetting.value = bubbleGate.setting()
  }

  /** The Android settings page that changes [setting]. */
  fun bubbleSettingsIntent(setting: BubbleSetting): Intent = bubbleGate.settingsIntent(setting)

  /** Android's own page for the app's bubble setting. */
  fun bubbleSettingsIntent(): Intent = bubbleGate.bubbleSettingsIntent()

  /** The app details page, when a device has no settings page for [bubbleSettingsIntent]. */
  fun appDetailsIntent(): Intent = bubbleGate.appDetailsIntent()

  /**
   * Sets [key] to [value] with every write and dialog the old screens tied to it; [onSaved] runs
   * once the change is stored, and not when it could not be.
   */
  fun set(
    key: String,
    value: Any?,
    canReadUsageStats: Boolean = Utils.canReadUsageStats(context),
    onSaved: () -> Unit = {},
  ) {
    val result = SettingsRules.change(key, value, values.value, canReadUsageStats)
    if (result.dialogs.isNotEmpty()) dialogs.update { it + result.dialogs }
    viewModelScope.launch {
      if (!save(result.writes)) return@launch
      onSaved()
      if (key in APP_KEYS) loadAppLabels()
      if (key == SettingsKeyTable.WEB_HEADS_COLOR && value is Int) {
        // Heads on screen take the new colour once it is stored, as they did from the old screen.
        eventBus.tryEmit(Event.WebHeadEvent.ColourChanged(value))
      }
    }
  }

  fun chooseMode(mode: BrowsingMode, overlayGranted: Boolean, notificationsAllowed: Boolean) {
    if (mode == BrowsingMode.NativeBubbles) refreshBubbleSetting()
    apply(SettingsRules.chooseMode(mode, overlayGranted, notificationsAllowed))
  }

  /** Back from the overlay setting; nothing changes when the permission is still missing. */
  fun onOverlayResult(granted: Boolean, notificationsAllowed: Boolean) {
    if (granted) apply(SettingsRules.overlayGranted(notificationsAllowed))
  }

  /**
   * Closes the dialog on screen; the native bubbles warning is followed by the notification ask and
   * the bubble setting explainer.
   */
  fun dismissDialog(notificationsAllowed: Boolean = true) {
    val closed = dialogs.value.firstOrNull() ?: return
    val after = if (closed == SettingsDialog.NativeBubblesWarning) {
      SettingsRules.afterBubblesWarning(notificationsAllowed, bubbleGate.preference())
    } else {
      emptyList()
    }
    dialogs.update { current -> if (current.firstOrNull() == closed) after + current.drop(1) else current }
  }

  /** After the usage access dialog: the app colour box follows the permission, as before. */
  fun syncAppColour(canReadUsageStats: Boolean) {
    if (!canReadUsageStats && values.value.bool(SettingsKeyTable.DYNAMIC_COLOR_APP)) {
      write(mapOf(SettingsKeyTable.DYNAMIC_COLOR_APP to false))
    }
  }

  /** Opens the native bubbles guide in a tab. */
  fun openBubblesGuide(activityContext: Context) {
    tabsManager.openUrl(activityContext, Website(BUBBLES_GUIDE_URL), true, false, false, false, Privacy.Normal)
  }

  /** Reads the names of the provider, the secondary browser and the favourite share app. */
  fun refreshAppLabels() {
    viewModelScope.launch { loadAppLabels() }
  }

  private suspend fun loadAppLabels() {
    appLabels.value = withContext(Dispatchers.IO) {
      // The provider row reads the provider the way the old card did: a missing package falls
      // back to the default provider, which is stored.
      val provider = preferences.customTabPackage()
      val secondary = preferences.secondaryBrowserPackage()
      val favShare = preferences.favSharePackage()
      AppLabels(
        providerPackage = provider,
        providerName = provider?.let { Utils.getAppNameWithPackage(context, it) },
        secondaryPackage = secondary,
        secondaryName = secondary?.let { Utils.getAppNameWithPackage(context, it) },
        favSharePackage = favShare,
        favShareName = favShare?.let { Utils.getAppNameWithPackage(context, it) },
      )
    }
  }

  /** Stores the app chosen for [key]; [onSaved] runs once it is stored. */
  fun setApp(key: String, component: ComponentName, onSaved: () -> Unit = {}) =
    set(key, component.flattenToString(), onSaved = onSaved)

  private fun apply(result: RuleResult) {
    write(result.writes)
    if (result.dialogs.isNotEmpty()) dialogs.update { it + result.dialogs }
  }

  private fun write(writes: Map<String, Any?>) {
    viewModelScope.launch { save(writes) }
  }

  /** Stores [writes] in one edit; a failed write is logged and reported on [writeFailures]. */
  private suspend fun save(writes: Map<String, Any?>): Boolean {
    if (writes.isEmpty()) return true
    return try {
      repository.setValues(writes)
      true
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Timber.e(e, "Settings could not be saved")
      writeFailures.tryEmit(Unit)
      false
    }
  }

  companion object {
    const val BUBBLES_GUIDE_URL = "https://github.com/arunkumar9t2/lynket-browser/wiki/Android-10-Bubbles-Guide"
    private val APP_KEYS = setOf(SettingsKeyTable.SECONDARY_BROWSER, SettingsKeyTable.FAV_SHARE, SettingsKeyTable.PREFERRED_PACKAGE)
  }
}
