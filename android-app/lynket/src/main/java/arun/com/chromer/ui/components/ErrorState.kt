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

package arun.com.chromer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The one error state of the app: a blob in errorContainer, a title, a body, an outlined Retry
 * (only where retrying can help) and a filled primary action. [compact] fits it inside a card.
 * [showBlob] false drops the picture: a short window loses it first, so the title and the actions
 * stay. [retryEnabled] false draws Retry disabled while a retry is in progress, so a second tap
 * does nothing. [bodyMaxLines] holds a long body, such as an address, to that many lines.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ErrorState(
  title: String,
  body: String,
  modifier: Modifier = Modifier,
  icon: ImageVector = Icons.Outlined.ErrorOutline,
  retryLabel: String? = null,
  onRetry: (() -> Unit)? = null,
  retryEnabled: Boolean = true,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  showBlob: Boolean = true,
  compact: Boolean = false,
  bodyMaxLines: Int = Int.MAX_VALUE,
) {
  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = if (compact) 16.dp else 24.dp, vertical = if (compact) 16.dp else 32.dp)
      .testTag("error-state"),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (showBlob) {
      Box(Modifier.testTag("error-state-blob")) {
        StateBlob(
          icon = icon,
          container = MaterialTheme.colorScheme.errorContainer,
          content = MaterialTheme.colorScheme.onErrorContainer,
          size = if (compact) 64.dp else 96.dp,
        )
      }
    }
    Text(
      text = title,
      style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onSurface,
      textAlign = TextAlign.Center,
    )
    Text(
      text = body,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
      maxLines = bodyMaxLines,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.widthIn(max = 360.dp),
    )
    // The actions wrap onto a second line when the text is large, so each label stays whole.
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (retryLabel != null && onRetry != null) {
        OutlinedButton(onClick = onRetry, enabled = retryEnabled, modifier = Modifier.heightIn(min = 48.dp)) { Text(retryLabel) }
      }
      if (actionLabel != null && onAction != null) {
        Button(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) { Text(actionLabel) }
      }
    }
  }
}

/**
 * A full-page error that every window can use: the content fills the page and scrolls when it is
 * taller, so each action stays reachable in a short window or at a large text size. The picture
 * goes first: [content] gets `showBlob` false below [ERROR_BLOB_MIN_HEIGHT], raised with the text
 * size. [contentPadding] keeps room for bars drawn over the page.
 */
@Composable
fun ReachableErrorState(
  modifier: Modifier = Modifier,
  verticalArrangement: Arrangement.Vertical = Arrangement.Center,
  contentPadding: PaddingValues = PaddingValues(0.dp),
  content: @Composable ColumnScope.(showBlob: Boolean) -> Unit,
) {
  BoxWithConstraints(modifier.fillMaxSize()) {
    // The words grow with the text size and the picture does not, so the line grows with it.
    // The bars drawn over the page take room from the column, so the picture is judged by what is left.
    val room = maxHeight - contentPadding.calculateTopPadding() - contentPadding.calculateBottomPadding()
    val showBlob = room >= ERROR_BLOB_MIN_HEIGHT * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Column(
      Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .heightIn(min = if (constraints.hasBoundedHeight) maxHeight else 0.dp)
        .padding(contentPadding),
      verticalArrangement = verticalArrangement,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      content(showBlob)
    }
  }
}

/**
 * The page height below which the error picture leaves at the default text size: the picture, the
 * title, two lines of body, the actions and their gaps take about 330 dp. A larger text size raises it.
 */
internal val ERROR_BLOB_MIN_HEIGHT = 360.dp
