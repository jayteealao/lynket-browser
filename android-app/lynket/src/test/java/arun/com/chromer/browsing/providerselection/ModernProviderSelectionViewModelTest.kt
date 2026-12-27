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

import app.cash.turbine.test
import arun.com.chromer.data.apps.AppRepository
import android.net.Uri
import arun.com.chromer.data.apps.model.Provider
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository.UserPreferences
import arun.com.chromer.home.MainDispatcherRule
import arun.com.chromer.util.events.Event
import arun.com.chromer.util.events.EventBus
import com.google.common.truth.Truth.assertThat
import io.mockk.*
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Phase 5: Unit tests for ModernProviderSelectionViewModel
 *
 * Tests the ViewModel's:
 * - Provider loading with RxJava interop
 * - UI state transitions (Loading → Success → Error)
 * - Provider selection (installed vs non-installed)
 * - WebView selection
 * - Preferences integration
 * - Refresh functionality
 * - Provider change notifications
 *
 * Uses:
 * - MockK for mocking AppRepository, UserPreferencesRepository, EventBus
 * - Turbine for testing StateFlow emissions
 * - Truth for assertions
 * - Coroutines Test for async operations
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ModernProviderSelectionViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    // Mocked dependencies
    private lateinit var appRepository: AppRepository
    private lateinit var preferencesRepository: UserPreferencesRepository
    private lateinit var eventBus: EventBus

    // System under test
    private lateinit var viewModel: ModernProviderSelectionViewModel

    @Before
    fun setup() {
        appRepository = mockk()
        preferencesRepository = mockk()
        eventBus = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        clearAllMocks()
    }

    /**
     * Helper to create ViewModel
     */
    private fun createViewModel(): ModernProviderSelectionViewModel {
        return ModernProviderSelectionViewModel(
            appRepository = appRepository,
            preferencesRepository = preferencesRepository,
            eventBus = eventBus
        )
    }

    // Provider icons are not read by the ViewModel; one relaxed mock stands in for android.net.Uri on the JVM.
    private val iconUri: Uri = mockk(relaxed = true)

    /**
     * Helper to create sample providers
     */
    private fun createSampleProviders(): List<Provider> {
        return listOf(
            Provider(
                packageName = "com.android.chrome",
                appName = "Chrome",
                iconUri = iconUri,
                installed = true
            ),
            Provider(
                packageName = "com.brave.browser",
                appName = "Brave",
                iconUri = iconUri,
                installed = true
            ),
            Provider(
                packageName = "com.opera.browser",
                appName = "Opera",
                iconUri = iconUri,
                installed = false // Not installed
            )
        )
    }

    /**
     * Helper to create user preferences
     */
    private fun createPreferences(
        customTabPackage: String? = "com.android.chrome",
        useWebView: Boolean = false
    ): UserPreferences {
        return UserPreferences(
            preferredCustomTabPackage = customTabPackage,
            useWebView = useWebView
        )
    }

    // ========== Initial State Tests ==========

    @Test
    fun `uiState starts with Loading and automatically loads providers`() = runTest {
        // Given: Repository with empty providers
        coEvery { appRepository.allProviders() } returns emptyList()
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())

        // When: ViewModel is created
        viewModel = createViewModel()

        // Then: Should start with Loading
        viewModel.uiState.test {
            val loading = awaitItem()
            assertThat(loading).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Loading::class.java)

            // With no provider at all the screen shows the no-provider state
            advanceUntilIdle()
            val none = awaitItem() as ModernProviderSelectionViewModel.ProviderSelectionUiState.NoProvider
            assertThat(none.providers).isEmpty()
            assertThat(none.usingWebView).isFalse()

            cancelAndIgnoreRemainingEvents()
        }
    }

    // ========== Load Providers Tests ==========

    @Test
    fun `loadProviders emits Success with providers when successful`() = runTest {
        // Given: Repository with sample providers
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())

        // When: ViewModel is created
        viewModel = createViewModel()
        advanceUntilIdle()

        // Then: Should emit Success with providers
        val state = viewModel.uiState.value
        assertThat(state).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Success::class.java)
        val successState = state as ModernProviderSelectionViewModel.ProviderSelectionUiState.Success
        assertThat(successState.providers).hasSize(3)
        assertThat(successState.providers[0].packageName).isEqualTo("com.android.chrome")
        assertThat(successState.providers[1].packageName).isEqualTo("com.brave.browser")
        assertThat(successState.providers[2].installed).isFalse()
    }

    @Test
    fun `loadProviders handles repository errors`() = runTest {
        // Given: Repository that throws error
        coEvery { appRepository.allProviders() } throws RuntimeException("Failed to load")
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())

        // When: ViewModel is created
        viewModel = createViewModel()
        advanceUntilIdle()

        // Then: Should emit Error state
        val state = viewModel.uiState.value
        assertThat(state).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Error::class.java)
        val errorState = state as ModernProviderSelectionViewModel.ProviderSelectionUiState.Error
        assertThat(errorState.message).contains("Failed to load")
    }

    @Test
    fun `loadProviders includes current preferences`() = runTest {
        // Given: Repository with providers and preferences
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(
            createPreferences(customTabPackage = "com.brave.browser", useWebView = false)
        )

        // When: ViewModel is created
        viewModel = createViewModel()
        advanceUntilIdle()

        // Then: Success state should include preferences
        val state = viewModel.uiState.value as ModernProviderSelectionViewModel.ProviderSelectionUiState.Success
        assertThat(state.selectedPackage).isEqualTo("com.brave.browser")
        assertThat(state.usingWebView).isFalse()
    }

    @Test
    fun `loadProviders shows WebView preference`() = runTest {
        // Given: Preferences with WebView enabled
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(
            createPreferences(customTabPackage = null, useWebView = true)
        )

        // When: ViewModel is created
        viewModel = createViewModel()
        advanceUntilIdle()

        // Then: Success state should show WebView
        val state = viewModel.uiState.value as ModernProviderSelectionViewModel.ProviderSelectionUiState.Success
        assertThat(state.usingWebView).isTrue()
        assertThat(state.selectedPackage).isNull()
    }

    // ========== Select Provider Tests ==========

    @Test
    fun `selectProvider sets installed provider as default`() = runTest {
        // Given: ViewModel with providers
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        coEvery { preferencesRepository.setCustomTabPackage(any()) } just Runs

        viewModel = createViewModel()
        advanceUntilIdle()

        // When: Selecting an installed provider
        val brave = sampleProviders[1] // Brave is installed
        var notSaved = 0
        viewModel.selectProvider(brave, onNotSaved = { notSaved++ })
        advanceUntilIdle()

        // Then: Should set as default, with no failure told
        assertThat(notSaved).isEqualTo(0)
        coVerify { preferencesRepository.setCustomTabPackage("com.brave.browser") }
    }

    @Test
    fun `selectProvider disables WebView when selecting provider`() = runTest {
        // Given: ViewModel with WebView enabled
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(
            createPreferences(useWebView = true)
        )
        coEvery { preferencesRepository.setCustomTabPackage(any()) } just Runs
        coEvery { preferencesRepository.setUseWebView(any()) } just Runs

        viewModel = createViewModel()
        advanceUntilIdle()

        // When: Selecting a provider while WebView is enabled
        val chrome = sampleProviders[0]
        viewModel.selectProvider(chrome)
        advanceUntilIdle()

        // Then: the package is stored; the same edit turns WebView off
        coVerify { preferencesRepository.setCustomTabPackage("com.android.chrome") }
        coVerify(exactly = 0) { preferencesRepository.setUseWebView(any()) }
        verify { eventBus.tryEmit(Event.SettingsEvent.ProviderChanged) }
    }

    @Test
    fun `selectProvider ignores non-installed providers`() = runTest {
        // Given: ViewModel with providers
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        coEvery { preferencesRepository.setCustomTabPackage(any()) } just Runs

        viewModel = createViewModel()
        advanceUntilIdle()

        // When: Selecting a non-installed provider
        val opera = sampleProviders[2] // Opera is not installed
        viewModel.selectProvider(opera)
        advanceUntilIdle()

        // Then: Should NOT set as default
        coVerify(exactly = 0) { preferencesRepository.setCustomTabPackage(any()) }
    }

    @Test
    fun `selectProvider reloads providers after selection`() = runTest {
        // Given: ViewModel with providers
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        coEvery { preferencesRepository.setCustomTabPackage(any()) } just Runs

        viewModel = createViewModel()
        advanceUntilIdle()

        // When: Selecting a provider
        val brave = sampleProviders[1]
        viewModel.selectProvider(brave)
        advanceUntilIdle()

        // Then: Should reload providers (called twice: init + after select)
        coVerify(exactly = 2) { appRepository.allProviders() }
    }

    @Test
    fun `selectProvider handles errors gracefully`() = runTest {
        // Given: ViewModel with preferences that fail to save
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        coEvery { preferencesRepository.setCustomTabPackage(any()) } throws RuntimeException("Save failed")

        viewModel = createViewModel()
        advanceUntilIdle()

        // When: Selecting a provider (should not crash)
        val chrome = sampleProviders[0]
        var notSaved = 0
        viewModel.selectProvider(chrome, onNotSaved = { notSaved++ })
        advanceUntilIdle()

        // Then: no crash, the person is told once, and nobody hears of a change that did not happen
        assertThat(notSaved).isEqualTo(1)
        verify(exactly = 0) { eventBus.tryEmit(Event.SettingsEvent.ProviderChanged) }
        coVerify { preferencesRepository.setCustomTabPackage("com.android.chrome") }
    }

    // ========== Select WebView Tests ==========

    @Test
    fun `selectWebView enables WebView in preferences`() = runTest {
        // Given: ViewModel with providers
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        coEvery { preferencesRepository.setUseWebView(any()) } just Runs
        coEvery { preferencesRepository.setCustomTabPackage(any()) } just Runs

        viewModel = createViewModel()
        advanceUntilIdle()

        // When: Selecting WebView
        viewModel.selectWebView()
        advanceUntilIdle()

        // Then: WebView is on and the stored provider package is kept, as on the old screen
        coVerify { preferencesRepository.setUseWebView(true) }
        coVerify(exactly = 0) { preferencesRepository.setCustomTabPackage(any()) }
        verify { eventBus.tryEmit(Event.SettingsEvent.ProviderChanged) }
    }

    @Test
    fun `selectWebView reloads providers after selection`() = runTest {
        // Given: ViewModel
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        coEvery { preferencesRepository.setUseWebView(any()) } just Runs
        coEvery { preferencesRepository.setCustomTabPackage(any()) } just Runs

        viewModel = createViewModel()
        advanceUntilIdle()

        // When: Selecting WebView
        viewModel.selectWebView()
        advanceUntilIdle()

        // Then: Should reload providers
        coVerify(exactly = 2) { appRepository.allProviders() }
    }

    @Test
    fun `selectWebView handles errors gracefully`() = runTest {
        // Given: ViewModel with preferences that fail to save
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        coEvery { preferencesRepository.setUseWebView(any()) } throws RuntimeException("Save failed")

        viewModel = createViewModel()
        advanceUntilIdle()

        // When: Selecting WebView (should not crash)
        var notSaved = 0
        viewModel.selectWebView(onNotSaved = { notSaved++ })
        advanceUntilIdle()

        // Then: no crash, the person is told once, and nobody hears of a change that did not happen
        assertThat(notSaved).isEqualTo(1)
        verify(exactly = 0) { eventBus.tryEmit(Event.SettingsEvent.ProviderChanged) }
        coVerify { preferencesRepository.setUseWebView(true) }
    }

    // ========== Refresh Tests ==========

    @Test
    fun `refresh reloads providers`() = runTest {
        // Given: ViewModel
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())

        viewModel = createViewModel()
        advanceUntilIdle()

        // When: Calling refresh
        viewModel.refresh()
        advanceUntilIdle()

        // Then: Should reload providers (called twice)
        coVerify(exactly = 2) { appRepository.allProviders() }
    }

    // ========== State Transitions Tests ==========

    @Test
    fun `uiState transitions from Loading to Success`() = runTest {
        // Given: Repository with providers
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())

        // When: Creating ViewModel and observing state
        viewModel = createViewModel()

        viewModel.uiState.test {
            // Should start with Loading
            val loading = awaitItem()
            assertThat(loading).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Loading::class.java)

            // Then transition to Success
            advanceUntilIdle()
            val success = awaitItem() as ModernProviderSelectionViewModel.ProviderSelectionUiState.Success
            assertThat(success.providers).hasSize(3)
            assertThat(success.selectedPackage).isNotNull()

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `uiState transitions from Loading to Error on failure`() = runTest {
        // Given: Repository that fails
        coEvery { appRepository.allProviders() } throws RuntimeException("Network error")
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())

        // When: Creating ViewModel
        viewModel = createViewModel()

        viewModel.uiState.test {
            // Loading
            assertThat(awaitItem()).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Loading::class.java)

            // Error
            advanceUntilIdle()
            val error = awaitItem() as ModernProviderSelectionViewModel.ProviderSelectionUiState.Error
            assertThat(error.message).contains("Network error")

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `selecting provider updates UI state`() = runTest {
        // Given: ViewModel with providers
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders andThen
            sampleProviders // Second call after selection
        every { preferencesRepository.userPreferencesFlow } returns flowOf(
            createPreferences(customTabPackage = "com.android.chrome")
        ) andThen flowOf(
            createPreferences(customTabPackage = "com.brave.browser") // After selection
        )
        coEvery { preferencesRepository.setCustomTabPackage(any()) } just Runs

        viewModel = createViewModel()

        viewModel.uiState.test {
            // Initial Loading
            skipItems(1)

            // Initial Success
            advanceUntilIdle()
            val initial = awaitItem() as ModernProviderSelectionViewModel.ProviderSelectionUiState.Success
            assertThat(initial.selectedPackage).isEqualTo("com.android.chrome")

            // Select Brave
            viewModel.selectProvider(sampleProviders[1])

            // Loading again
            assertThat(awaitItem()).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Loading::class.java)

            // Success with updated selection
            advanceUntilIdle()
            val updated = awaitItem() as ModernProviderSelectionViewModel.ProviderSelectionUiState.Success
            assertThat(updated.selectedPackage).isEqualTo("com.brave.browser")

            cancelAndIgnoreRemainingEvents()
        }
    }

    // ========== Edge Cases Tests ==========

    @Test
    fun `handles empty providers list`() = runTest {
        // Given: Repository with no providers
        coEvery { appRepository.allProviders() } returns emptyList()
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())

        // When: ViewModel is created
        viewModel = createViewModel()
        advanceUntilIdle()

        // Then: the no-provider state
        val state = viewModel.uiState.value as ModernProviderSelectionViewModel.ProviderSelectionUiState.NoProvider
        assertThat(state.providers).isEmpty()
    }

    @Test
    fun `providers that are all missing show the no-provider state`() = runTest {
        coEvery { appRepository.allProviders() } returns createSampleProviders().map { it.copy(installed = false) }
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences(useWebView = true))

        viewModel = createViewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value as ModernProviderSelectionViewModel.ProviderSelectionUiState.NoProvider
        assertThat(state.providers).hasSize(3)
        assertThat(state.usingWebView).isTrue()
    }

    @Test
    fun `handles null custom tab package preference`() = runTest {
        // Given: Preferences with null custom tab package
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(
            createPreferences(customTabPackage = null)
        )

        // When: ViewModel is created
        viewModel = createViewModel()
        advanceUntilIdle()

        // Then: Should handle gracefully
        val state = viewModel.uiState.value as ModernProviderSelectionViewModel.ProviderSelectionUiState.Success
        assertThat(state.selectedPackage).isNull()
    }

    @Test
    fun `manual loadProviders call reloads state`() = runTest {
        // Given: ViewModel
        val sampleProviders = createSampleProviders()
        coEvery { appRepository.allProviders() } returns emptyList() andThen
            sampleProviders
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())

        viewModel = createViewModel()
        advanceUntilIdle()

        assertThat(viewModel.uiState.value).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.NoProvider::class.java)

        // When: Manually calling loadProviders
        viewModel.loadProviders()
        advanceUntilIdle()

        // Then: Should reload
        val state = viewModel.uiState.value as ModernProviderSelectionViewModel.ProviderSelectionUiState.Success
        assertThat(state.providers).hasSize(3)
    }

    @Test
    fun cancelledLoadLeavesStateUnchanged() = runTest {
        // Given: a provider load that is still running
        coEvery { appRepository.allProviders() } coAnswers { awaitCancellation() }
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        viewModel = createViewModel()
        advanceUntilIdle()
        assertThat(viewModel.uiState.value).isEqualTo(ModernProviderSelectionViewModel.ProviderSelectionUiState.Loading)

        // When: the view model's work is cancelled, as clearing the view model does
        viewModel.viewModelScope.cancel()
        advanceUntilIdle()

        // Then: the cancellation is not reported as an error
        assertThat(viewModel.uiState.value).isEqualTo(ModernProviderSelectionViewModel.ProviderSelectionUiState.Loading)
    }

    // ========== A choice outlives the screen ==========

    @Test
    fun aChosenProviderIsStoredAfterTheScreenHasGone() = runTest {
        // Given: a slow store, and the view model of a screen that closes as soon as Use is tapped
        coEvery { appRepository.allProviders() } returns createSampleProviders()
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        var stored: String? = null
        coEvery { preferencesRepository.setCustomTabPackage(any()) } coAnswers {
            delay(1_000)
            stored = firstArg()
        }
        // The app's scope: on the test clock, and not a background scope, which advanceUntilIdle leaves alone.
        val appScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        viewModel = ModernProviderSelectionViewModel(appRepository, preferencesRepository, eventBus, appScope = appScope)
        advanceUntilIdle()

        // When: Use is tapped and the screen's view model is cleared at once
        viewModel.selectProvider(createSampleProviders()[1])
        viewModel.viewModelScope.cancel()
        advanceUntilIdle()

        // Then: the choice is stored and the change is announced all the same
        assertThat(stored).isEqualTo("com.brave.browser")
        verify { eventBus.tryEmit(Event.SettingsEvent.ProviderChanged) }
        appScope.cancel()
    }

    @Test
    fun webViewChosenIsStoredAfterTheScreenHasGone() = runTest {
        coEvery { appRepository.allProviders() } returns createSampleProviders()
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        var stored: Boolean? = null
        coEvery { preferencesRepository.setUseWebView(any()) } coAnswers {
            delay(1_000)
            stored = firstArg()
        }
        // The app's scope: on the test clock, and not a background scope, which advanceUntilIdle leaves alone.
        val appScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        viewModel = ModernProviderSelectionViewModel(appRepository, preferencesRepository, eventBus, appScope = appScope)
        advanceUntilIdle()

        viewModel.selectWebView()
        viewModel.viewModelScope.cancel()
        advanceUntilIdle()

        assertThat(stored).isTrue()
        verify { eventBus.tryEmit(Event.SettingsEvent.ProviderChanged) }
        appScope.cancel()
    }

    // ========== A refresh keeps the shown list ==========

    private val chromeOnly get() = createSampleProviders().take(1)
    private val firefox get() = Provider(packageName = "org.mozilla.firefox", appName = "Firefox", iconUri = iconUri, installed = true)

    @Test
    fun refreshWithAListShownGetsTheNewListWithNoLoadingState() = runTest {
        coEvery { appRepository.allProviders() } returnsMany listOf(chromeOnly, chromeOnly + firefox)
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.uiState.test {
            assertThat((awaitItem() as ModernProviderSelectionViewModel.ProviderSelectionUiState.Success).providers).hasSize(1)
            viewModel.refresh()
            val next = awaitItem()
            assertThat(next).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Success::class.java)
            assertThat((next as ModernProviderSelectionViewModel.ProviderSelectionUiState.Success).providers.map { it.packageName })
                .containsExactly("com.android.chrome", "org.mozilla.firefox")
            expectNoEvents()
        }
    }

    @Test
    fun refreshFromNoProviderThatFindsChromeShowsTheList() = runTest {
        val missing = Provider(packageName = "com.android.chrome", appName = "Chrome", iconUri = iconUri, installed = false)
        coEvery { appRepository.allProviders() } returnsMany listOf(listOf(missing), chromeOnly)
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.uiState.test {
            assertThat(awaitItem()).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.NoProvider::class.java)
            viewModel.refresh()
            assertThat(awaitItem()).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Success::class.java)
            expectNoEvents()
        }
    }

    @Test
    fun refreshFromAnErrorShowsLoadingFirst() = runTest {
        coEvery { appRepository.allProviders() } throws RuntimeException("disk") andThen chromeOnly
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.uiState.test {
            assertThat(awaitItem()).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Error::class.java)
            viewModel.refresh()
            assertThat(awaitItem()).isEqualTo(ModernProviderSelectionViewModel.ProviderSelectionUiState.Loading)
            assertThat(awaitItem()).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Success::class.java)
        }
    }

    @Test
    fun aRefreshThatFailsKeepsTheShownList() = runTest {
        coEvery { appRepository.allProviders() } returns chromeOnly andThenThrows RuntimeException("disk")
        every { preferencesRepository.userPreferencesFlow } returns flowOf(createPreferences())
        viewModel = createViewModel()
        advanceUntilIdle()
        val shown = viewModel.uiState.value

        viewModel.refresh()
        advanceUntilIdle()

        assertThat(shown).isInstanceOf(ModernProviderSelectionViewModel.ProviderSelectionUiState.Success::class.java)
        assertThat(viewModel.uiState.value).isEqualTo(shown)
    }
}
