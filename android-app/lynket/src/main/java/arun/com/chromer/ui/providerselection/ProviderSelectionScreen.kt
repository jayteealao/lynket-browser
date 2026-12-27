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

package arun.com.chromer.ui.providerselection

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import arun.com.chromer.R
import arun.com.chromer.browsing.providerselection.ModernProviderSelectionViewModel
import arun.com.chromer.browsing.providerselection.ModernProviderSelectionViewModel.ProviderSelectionUiState
import arun.com.chromer.data.apps.model.Provider
import arun.com.chromer.shared.Constants
import arun.com.chromer.ui.components.ErrorState
import arun.com.chromer.ui.components.LoadingList
import arun.com.chromer.ui.navigation.LynketNavigator
import arun.com.chromer.ui.navigation.dropUnlessResumedWith
import arun.com.chromer.ui.settings.components.RowControl
import arun.com.chromer.ui.settings.components.RowIcon
import arun.com.chromer.ui.settings.components.SettingsGroup
import arun.com.chromer.ui.settings.components.SettingsRow
import arun.com.chromer.ui.settings.components.SettingsScaffold
import arun.com.chromer.ui.settings.components.settingsColumn
import arun.com.chromer.util.Utils
import coil3.compose.AsyncImage
import androidx.compose.ui.tooling.preview.Preview
import arun.com.chromer.ui.theme.ChromerTheme

/**
 * Custom Tab provider: the System WebView first, then every known or installed provider, as on the
 * old screen. A provider opens its details with Use or Install; WebView asks first. With no
 * provider at all the screen offers WebView or Chrome.
 */
@Composable
fun ProviderSelectionScreen(
  navigator: LynketNavigator,
  viewModel: ModernProviderSelectionViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  // A choice closes the screen before it is stored, so a failure is told over whatever shows then.
  val appContext = context.applicationContext
  val notSaved = { Toast.makeText(appContext, R.string.setting_not_saved, Toast.LENGTH_LONG).show() }
  ProviderSelectionRoute(
    navigator = navigator,
    state = state,
    selectProvider = { provider -> viewModel.selectProvider(provider, notSaved) },
    selectWebView = { viewModel.selectWebView(notSaved) },
    refresh = viewModel::refresh,
    openPlayStore = { packageName -> Utils.openPlayStore(context, packageName) },
  )
}

/**
 * The screen with its navigation: Back, Use and Use WebView close this screen once. Each is dropped
 * while a screen transition runs, so a second quick tap cannot close the screen under it too. Each
 * return to the screen reads the providers again, keeping the shown list until the new one is ready.
 */
@Composable
internal fun ProviderSelectionRoute(
  navigator: LynketNavigator,
  state: ProviderSelectionUiState,
  selectProvider: (Provider) -> Unit,
  selectWebView: () -> Unit,
  refresh: () -> Unit,
  openPlayStore: (String) -> Unit,
) {
  // A browser installed from the store while the person was away is listed on return. The first
  // resume is the screen opening, which the view model has loaded for already. The mark is saved,
  // so a return after the activity was made again (a turn of the phone) still reads the list.
  var resumedOnce by rememberSaveable { mutableStateOf(false) }
  LifecycleResumeEffect(Unit) {
    if (resumedOnce) refresh() else resumedOnce = true
    onPauseOrDispose { }
  }
  ProviderSelectionContent(
    state = state,
    onBack = dropUnlessResumed { navigator.back() },
    onUseProvider = dropUnlessResumedWith { provider: Provider ->
      selectProvider(provider)
      navigator.back()
    },
    onInstall = { provider -> openPlayStore(provider.packageName) },
    onUseWebView = dropUnlessResumed {
      selectWebView()
      navigator.back()
    },
    onGetChrome = { openPlayStore(Constants.CHROME_PACKAGE) },
    onRetry = refresh,
  )
}

/** The stateless screen, for tests and goldens. */
@Composable
fun ProviderSelectionContent(
  state: ProviderSelectionUiState,
  onBack: () -> Unit,
  onUseProvider: (Provider) -> Unit,
  onInstall: (Provider) -> Unit,
  onUseWebView: () -> Unit,
  onGetChrome: () -> Unit,
  onRetry: () -> Unit,
) {
  var detailsFor by rememberSaveable { mutableStateOf<String?>(null) }
  var askWebView by rememberSaveable { mutableStateOf(false) }

  SettingsScaffold(title = stringResource(R.string.custom_tab_provider), onBack = onBack) {
    when (state) {
      ProviderSelectionUiState.Loading -> item("loading") { LoadingList(Modifier.settingsColumn()) }
      // The error's own message goes to the log only; the screen says what failed in words.
      is ProviderSelectionUiState.Error -> item("error") {
        ErrorState(
          title = stringResource(R.string.providers_error_title),
          body = stringResource(R.string.providers_error_body),
          retryLabel = stringResource(R.string.retry),
          onRetry = onRetry,
          modifier = Modifier.settingsColumn().testTag("providers-error"),
        )
      }
      is ProviderSelectionUiState.NoProvider -> item("no-provider") {
        ErrorState(
          title = stringResource(R.string.no_provider_title),
          body = stringResource(R.string.provider_missing_body),
          retryLabel = stringResource(R.string.use_webview),
          onRetry = onUseWebView,
          actionLabel = stringResource(R.string.get_chrome),
          onAction = onGetChrome,
          modifier = Modifier.settingsColumn().testTag("no-provider"),
        )
      }
      is ProviderSelectionUiState.Success -> providerList(
        state = state,
        onWebView = { askWebView = true },
        onProvider = { detailsFor = it.packageName },
      )
    }
  }

  val providers = (state as? ProviderSelectionUiState.Success)?.providers.orEmpty()
  providers.firstOrNull { it.packageName == detailsFor }?.let { provider ->
    ProviderDialog(
      provider = provider,
      onConfirm = {
        detailsFor = null
        if (provider.installed) onUseProvider(provider) else onInstall(provider)
      },
      onDismiss = { detailsFor = null },
    )
  }
  if (askWebView) {
    AlertDialog(
      onDismissRequest = { askWebView = false },
      title = { Text(stringResource(R.string.are_you_sure)) },
      text = { Text(stringResource(R.string.webview_disadvantages)) },
      confirmButton = {
        TextButton(onClick = {
          askWebView = false
          onUseWebView()
        }) { Text(stringResource(android.R.string.yes)) }
      },
      dismissButton = { TextButton(onClick = { askWebView = false }) { Text(stringResource(android.R.string.cancel)) } },
      modifier = Modifier.testTag("webview-dialog"),
    )
  }
}

private fun LazyListScope.providerList(
  state: ProviderSelectionUiState.Success,
  onWebView: () -> Unit,
  onProvider: (Provider) -> Unit,
) {
  item("providers") {
    SettingsGroup(label = stringResource(R.string.tab_providers), modifier = Modifier.settingsColumn()) {
      row {
        SettingsRow(
          title = stringResource(R.string.system_webview),
          summary = androidx.compose.ui.text.AnnotatedString(stringResource(R.string.webViewPros)),
          icon = RowIcon(Icons.Outlined.Public),
          control = RowControl.Radio(state.usingWebView),
          modifier = Modifier.testTag("provider-webview"),
          onClick = onWebView,
        )
      }
      state.providers.forEach { provider ->
        row {
          ProviderRow(
            provider = provider,
            selected = !state.usingWebView && provider.packageName == state.selectedPackage,
            onClick = { onProvider(provider) },
          )
        }
      }
    }
  }
}

@Composable
private fun ProviderRow(provider: Provider, selected: Boolean, onClick: () -> Unit) {
  val status = when {
    selected -> R.string.provider_current
    provider.installed -> R.string.provider_installed
    else -> R.string.provider_not_installed
  }
  Row(
    modifier = Modifier
      .heightIn(min = 56.dp)
      .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
      .padding(horizontal = 16.dp, vertical = 12.dp)
      .testTag("provider-${provider.packageName}"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    AsyncImage(model = provider.iconUri, contentDescription = null, modifier = Modifier.size(40.dp))
    Column(Modifier.weight(1f)) {
      Text(provider.appName, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
      Text(
        stringResource(status),
        style = MaterialTheme.typography.bodyMedium,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (provider.installed) {
      RadioButton(selected = selected, onClick = null)
    } else {
      Text(stringResource(R.string.install), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
  }
}

/** The old provider details: icon, features when known, and Use or Install. */
@Composable
private fun ProviderDialog(provider: Provider, onConfirm: () -> Unit, onDismiss: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { AsyncImage(model = provider.iconUri, contentDescription = null, modifier = Modifier.size(48.dp)) },
    title = { Text(provider.appName) },
    text = if (provider.features.isNotEmpty()) {
      {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(stringResource(R.string.features), style = MaterialTheme.typography.titleSmall)
          Text(provider.features.toString())
        }
      }
    } else null,
    confirmButton = {
      TextButton(onClick = onConfirm, modifier = Modifier.testTag("provider-confirm")) {
        Text(stringResource(if (provider.installed) R.string.use else R.string.install))
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    modifier = Modifier.testTag("provider-dialog"),
  )
}

@Preview(name = "Providers that could not be loaded")
@Composable
private fun ProviderErrorPreview() {
  ChromerTheme {
    ProviderSelectionContent(
      state = ProviderSelectionUiState.Error("preview"),
      onBack = {},
      onUseProvider = {},
      onInstall = {},
      onUseWebView = {},
      onGetChrome = {},
      onRetry = {},
    )
  }
}

@Preview(name = "Providers loading")
@Composable
private fun ProviderLoadingPreview() {
  ChromerTheme {
    ProviderSelectionContent(
      state = ProviderSelectionUiState.Loading,
      onBack = {},
      onUseProvider = {},
      onInstall = {},
      onUseWebView = {},
      onGetChrome = {},
      onRetry = {},
    )
  }
}
