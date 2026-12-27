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

package arun.com.chromer.ui.settings.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** One choice of a list setting: the stored value and its label. */
data class ListChoice<T>(val value: T, val label: String)

/**
 * The single-choice sheet of a list setting (preferred action, animation, speed, web head spawn
 * and size, article theme, minimize behaviour). A tap on a choice reports it to [onSelect] at once;
 * the sheet then slides away and [onDismiss] runs when it is gone, so the caller closes the sheet
 * only in [onDismiss]. A second tap while it slides away is ignored. Every choice in the app is a
 * bottom sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> ListChoiceDialog(
  title: String,
  choices: List<ListChoice<T>>,
  selected: T,
  onSelect: (T) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val scope = rememberCoroutineScope()
  var closing by remember { mutableStateOf(false) }
  ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
    ListChoiceContent(title, choices, selected) { value ->
      if (!closing) {
        closing = true
        onSelect(value)
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
      }
    }
  }
}

/** The title and the choices of a list sheet; they scroll in a short window or at a large text size. */
@Composable
fun <T> ListChoiceContent(
  title: String,
  choices: List<ListChoice<T>>,
  selected: T,
  onSelect: (T) -> Unit,
) {
  Column(Modifier.testTag("list-dialog").verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
    Text(
      title,
      style = MaterialTheme.typography.titleLarge,
      modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
    )
    Column(Modifier.selectableGroup()) {
      choices.forEach { choice ->
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(choice.value == selected, role = Role.RadioButton) { onSelect(choice.value) }
            .padding(horizontal = 24.dp),
        ) {
          RadioButton(selected = choice.value == selected, onClick = null)
          Text(choice.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
        }
      }
    }
  }
}
