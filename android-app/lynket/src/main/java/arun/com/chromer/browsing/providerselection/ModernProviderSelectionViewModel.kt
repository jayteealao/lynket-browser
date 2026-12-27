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

package arun.com.chromer.browsing.providerselection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import arun.com.chromer.data.apps.AppRepository
import arun.com.chromer.data.apps.model.Provider
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.di.hilt.ApplicationScope
import arun.com.chromer.util.events.Event
import arun.com.chromer.util.events.EventBus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/**
 * Provider selection: the System WebView and every known or installed Custom Tabs provider. The
 * rules are the old screen's: choosing a provider stores its package and turns WebView off;
 * choosing WebView turns WebView on and keeps the stored package. With no enabled provider the
 * screen shows the no-provider error state.
 */
@HiltViewModel
class ModernProviderSelectionViewModel @Inject constructor(
    private val appRepository: AppRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val eventBus: EventBus,
    @ApplicationScope private val appScope: CoroutineScope? = null,
) : ViewModel() {

    /**
     * Where a choice is stored. The screen closes as soon as the person chooses, and closing it
     * clears this view model, so the store write and its event run on the app's scope and finish
     * after the screen has gone. Tests that pass no app scope use the view model's own.
     */
    private val writeScope: CoroutineScope get() = appScope ?: viewModelScope

    sealed interface ProviderSelectionUiState {
        data object Loading : ProviderSelectionUiState

        data class Success(
            val providers: List<Provider>,
            val selectedPackage: String?,
            val usingWebView: Boolean
        ) : ProviderSelectionUiState

        /** No enabled package can render Custom Tabs. */
        data class NoProvider(val providers: List<Provider>, val usingWebView: Boolean) : ProviderSelectionUiState

        /** The providers could not be read. [message] is for the log only; the screen says it in words. */
        data class Error(val message: String) : ProviderSelectionUiState
    }

    val uiState: StateFlow<ProviderSelectionUiState>
        field = MutableStateFlow<ProviderSelectionUiState>(ProviderSelectionUiState.Loading)

    init {
        loadProviders()
    }

    // A choice reloads the list from the app's scope, so the job is read on more than one thread.
    @Volatile
    private var loadJob: Job? = null

    /** Loads the providers afresh, showing the loading state first. */
    fun loadProviders() = load(showLoading = true)

    /**
     * Reads the providers again. A list on screen stays there until the new one is ready, and stays
     * if the read fails (the failure is logged); with no list shown, the loading state shows first.
     */
    fun refresh() {
        val shown = uiState.value.let { it is ProviderSelectionUiState.Success || it is ProviderSelectionUiState.NoProvider }
        load(showLoading = !shown)
    }

    private fun load(showLoading: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                if (showLoading) uiState.value = ProviderSelectionUiState.Loading
                val providers = appRepository.allProviders()
                val preferences = preferencesRepository.userPreferencesFlow.first()
                uiState.value = if (providers.none { it.installed }) {
                    ProviderSelectionUiState.NoProvider(providers, preferences.useWebView)
                } else {
                    ProviderSelectionUiState.Success(
                        providers = providers,
                        selectedPackage = preferences.preferredCustomTabPackage,
                        usingWebView = preferences.useWebView
                    )
                }
                Timber.d("Loaded ${providers.size} Custom Tab providers")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error loading providers")
                if (showLoading) {
                    uiState.value = ProviderSelectionUiState.Error(e.message ?: "Failed to load providers")
                }
            }
        }
    }

    /**
     * Stores [provider] as the Custom Tab provider and turns WebView off; not-installed ones are
     * ignored. [onNotSaved] runs on the main thread when the choice could not be stored, also after
     * the screen has closed, so it must not need the screen.
     */
    fun selectProvider(provider: Provider, onNotSaved: () -> Unit = {}) {
        if (!provider.installed) {
            Timber.w("Cannot select non-installed provider: ${provider.packageName}")
            return
        }
        writeScope.launch {
            try {
                // Stores the package and turns WebView off in one edit.
                preferencesRepository.setCustomTabPackage(provider.packageName)
                notifyProviderChanged()
                loadProviders()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error selecting provider")
                withContext(Dispatchers.Main) { onNotSaved() }
            }
        }
    }

    /** Uses the System WebView; the stored provider package stays, as before. [onNotSaved] as in [selectProvider]. */
    fun selectWebView(onNotSaved: () -> Unit = {}) {
        writeScope.launch {
            try {
                preferencesRepository.setUseWebView(true)
                notifyProviderChanged()
                loadProviders()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error selecting WebView")
                withContext(Dispatchers.Main) { onNotSaved() }
            }
        }
    }

    private fun notifyProviderChanged() {
        eventBus.tryEmit(Event.SettingsEvent.ProviderChanged)
    }
}
