package com.github.kr328.clash.settings.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common._new
import com.github.kr328.clash.common.cancel
import com.github.kr328.clash.common.delete
import com.github.kr328.clash.common.ok
import com.github.kr328.clash.common.reorder
import com.github.kr328.clash.common.reset
import com.github.kr328.clash.settings.Res
import com.github.kr328.clash.settings.key
import com.github.kr328.clash.settings.value
import com.github.kr328.clash.ui.component.TabbyScaffold
import com.github.kr328.clash.ui.icon.BaselineAdd
import com.github.kr328.clash.ui.icon.BaselineDragHandle
import com.github.kr328.clash.ui.icon.OutlineDelete
import com.github.kr328.clash.ui.icon.TabbyIcons
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Serializable
internal data class EditableTextMap(val title: String, val initialValues: Map<String, String>?) :
  NavKey

internal fun EntryProviderScope<NavKey>.editableTextMapScreenEntry(
  onDismiss: () -> Unit,
  onApply: (Map<String, String>?) -> Unit,
) {
  entry<EditableTextMap> { key ->
    EditableTextMapScreen(
      title = key.title,
      initialValues = key.initialValues,
      onDismiss = onDismiss,
      onApply = onApply,
    )
  }
}

@Composable
private fun EditableTextMapScreen(
  title: String,
  initialValues: Map<String, String>?,
  onDismiss: () -> Unit,
  onApply: (Map<String, String>?) -> Unit,
) {
  val values =
    remember(initialValues) {
      initialValues?.entries.orEmpty().map { it.toPair() }.toMutableStateList()
    }
  var showAddDialog by remember { mutableStateOf(false) }
  var editingKey by remember { mutableStateOf<String?>(null) }
  val lazyListState = rememberLazyListState()
  val reorderableLazyListState =
    rememberReorderableLazyListState(lazyListState) { from, to ->
      values.apply { add(to.index, removeAt(from.index)) }
    }

  TabbyScaffold(
    title = title,
    onBack = onDismiss,
    actions = {
      IconButton(onClick = { showAddDialog = true }) {
        Icon(
          imageVector = TabbyIcons.BaselineAdd,
          contentDescription = stringResource(CommonRes.string._new),
        )
      }
    },
  ) { innerPadding ->
    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      if (values.isEmpty()) {
        EmptyEditorContent(Modifier.weight(1f))
      } else {
        LazyColumn(state = lazyListState, modifier = Modifier.weight(1f)) {
          items(items = values, key = { it.first }) { entry ->
            val (key, value) = entry
            ReorderableItem(reorderableLazyListState, key = key) { _ ->
              ListItem(
                modifier =
                  Modifier.clickable {
                    editingKey = key
                    showAddDialog = true
                  },
                leadingContent = {
                  Icon(
                    imageVector = TabbyIcons.BaselineDragHandle,
                    contentDescription = stringResource(CommonRes.string.reorder),
                    modifier = Modifier.draggableHandle(),
                  )
                },
                trailingContent = {
                  IconButton(onClick = { values.remove(entry) }) {
                    Icon(
                      imageVector = TabbyIcons.OutlineDelete,
                      contentDescription = stringResource(CommonRes.string.delete),
                    )
                  }
                },
                supportingContent = { Text(value) },
                content = { Text(key) },
              )
              HorizontalDivider()
            }
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.End,
      ) {
        TextButton(onClick = { onApply(null) }) { Text(stringResource(CommonRes.string.reset)) }
        TextButton(onClick = onDismiss) { Text(stringResource(CommonRes.string.cancel)) }
        TextButton(onClick = { onApply(values.toMap()) }) {
          Text(stringResource(CommonRes.string.ok))
        }
      }
    }
  }

  if (showAddDialog) {
    val editingEntry = editingKey?.let { k -> values.firstOrNull { it.first == k } }
    MapEntryInputDialog(
      title = title,
      initialKey = editingEntry?.first.orEmpty(),
      initialValue = editingEntry?.second.orEmpty(),
      onDismiss = {
        showAddDialog = false
        editingKey = null
      },
      onConfirm = { key, valueText ->
        if (editingKey == null) {
          val index = values.indexOfFirst { it.first == key }
          if (index >= 0) values[index] = key to valueText else values.add(key to valueText)
        } else {
          val currentIdx = values.indexOfFirst { it.first == editingKey }
          val existingIndex = values.indexOfFirst { it.first == key }
          when {
            existingIndex < 0 || existingIndex == currentIdx -> {
              if (currentIdx >= 0) values[currentIdx] = key to valueText
            }
            else -> {
              values[existingIndex] = key to valueText
              if (currentIdx >= 0) values.removeAt(currentIdx)
            }
          }
        }

        showAddDialog = false
        editingKey = null
      },
    )
  }
}

@Composable
private fun MapEntryInputDialog(
  title: String,
  initialKey: String,
  initialValue: String,
  onDismiss: () -> Unit,
  onConfirm: (String, String) -> Unit,
) {
  var keyText by remember(initialKey) { mutableStateOf(initialTextFieldValue(initialKey)) }
  var valueText by remember(initialValue) { mutableStateOf(initialTextFieldValue(initialValue)) }
  val focusRequester = remember { FocusRequester() }
  val keyboardController = LocalSoftwareKeyboardController.current
  val confirmEnabled = keyText.text.isNotBlank() && valueText.text.isNotBlank()

  LaunchedEffect(Unit) {
    focusRequester.requestFocus()
    keyboardController?.show()
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
          value = keyText,
          onValueChange = { keyText = it },
          label = { Text(stringResource(Res.string.key)) },
          placeholder = { Text(stringResource(Res.string.key)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
        )
        OutlinedTextField(
          value = valueText,
          onValueChange = { valueText = it },
          label = { Text(stringResource(Res.string.value)) },
          placeholder = { Text(stringResource(Res.string.value)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onConfirm(keyText.text.trim(), valueText.text.trim()) },
        enabled = confirmEnabled,
      ) {
        Text(stringResource(CommonRes.string.ok))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(CommonRes.string.cancel)) }
    },
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun EditableTextMapScreenPreview() {
  EditableTextMapScreen(
    title = "hosts",
    initialValues = mapOf("example.com" to "127.0.0.1", "test.com" to "192.168.1.1"),
    onDismiss = {},
    onApply = {},
  )
}
