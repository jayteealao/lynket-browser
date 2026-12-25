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

package arun.com.chromer.tabs.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import arun.com.chromer.data.website.WebsiteRepository
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.tabs.TabsManager
import arun.com.chromer.tabs.TabsManager.Tab
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject

/** State of the Tabs screen. */
sealed interface TabsUiState {
  data object Loading : TabsUiState
  data class Loaded(val tabs: List<Tab>, val confirmCloseAll: Boolean = false, val refreshing: Boolean = false) : TabsUiState
  data class Error(val message: String) : TabsUiState
}

/**
 * Tabs: the browsing tasks Lynket has open. A tap brings that task forward; it never opens the page
 * again. A swipe or the close icon finishes the task; close all asks first.
 */
@HiltViewModel
class ModernTabsViewModel @Inject constructor(
  private val tabsManager: TabsManager,
  private val websiteRepository: WebsiteRepository,
) : ViewModel() {

  val uiState: StateFlow<TabsUiState>
    field = MutableStateFlow<TabsUiState>(TabsUiState.Loading)

  private var loadJob: Job? = null

  /** Shared by every load: a cancelled read holds its thread until the connection times out. */
  private val siteReads = Semaphore(MAX_SITE_READS)

  /**
   * Reads the open tasks and the site of each page, and stores nothing, since the list cannot tell
   * an incognito tab from a normal one. A site that is not stored is read from the network, so the
   * list waits only [SITES_WAIT_MS] for the sites; a slower one fills its row when it arrives, and
   * until then, or when the read fails, the row keeps the site it had. A new load cancels the one in
   * progress, so an older, slower read never replaces a newer list.
   */
  fun load() {
    uiState.update { if (it is TabsUiState.Loaded) it.copy(refreshing = true) else it }
    loadJob?.cancel()
    loadJob = viewModelScope.launch {
      try {
        val tabs = tabsManager.getActiveTabs()
        val sites = (uiState.value as? TabsUiState.Loaded)?.tabs.orEmpty().associate { it.url to it.website }.toMutableMap()
        var shown = false
        // One read per address: two tabs of one page share its site.
        val reads = tabs.map { it.url }.distinct().map { url ->
          launch {
            val site = siteReads.withPermit { readSite(url) }
            if (site != null) sites[url] = site
            if (shown) show(tabs, sites)
          }
        }
        withTimeoutOrNull(SITES_WAIT_MS) { reads.joinAll() }
        shown = true
        show(tabs, sites)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Timber.e(e, "Error loading tabs")
        uiState.value = TabsUiState.Error(e.message ?: "")
      }
    }
  }

  /** The site of [url], or null when nothing but its address is known. */
  private suspend fun readSite(url: String): Website? = try {
    websiteRepository.getWebsiteWithoutSaving(url).first().takeUnless { it.title.isNullOrEmpty() && it.faviconUrl.isNullOrEmpty() }
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    Timber.w(e, "No site for a tab")
    null
  }

  private fun show(tabs: List<Tab>, sites: Map<String, Website?>) = uiState.update {
    TabsUiState.Loaded(
      tabs = tabs.map { tab -> tab.copy(website = sites[tab.url]) },
      confirmCloseAll = (it as? TabsUiState.Loaded)?.confirmCloseAll == true && tabs.isNotEmpty(),
    )
  }

  /** Brings the tab's task forward. When no task holds it any more, the list reloads; nothing opens. */
  fun open(context: Context, tab: Tab) {
    val found = tabsManager.reOrderTab(context, tab)
    if (!found) load()
  }

  /** Finishes the task of this row, not another task of the same address. */
  fun close(context: Context, tab: Tab) {
    tabsManager.finishTab(context, tab)
    load()
  }

  fun requestCloseAll() = uiState.update { if (it is TabsUiState.Loaded) it.copy(confirmCloseAll = true) else it }

  fun dismissCloseAll() = uiState.update { if (it is TabsUiState.Loaded) it.copy(confirmCloseAll = false) else it }

  fun confirmCloseAll() {
    dismissCloseAll()
    viewModelScope.launch {
      try {
        tabsManager.closeAllTabs()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Timber.e(e, "Error closing all tabs")
      }
      load()
    }
  }

  private companion object {
    /** Stored sites arrive well within this; a page read from the network may not. */
    const val SITES_WAIT_MS = 300L

    /** Leaves most of the 64 IO threads to the rest of the app when many sites do not answer. */
    const val MAX_SITE_READS = 16
  }
}
