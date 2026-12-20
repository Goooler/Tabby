package com.github.kr328.clash.settings.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.ok
import com.github.kr328.clash.settings.Res
import com.github.kr328.clash.settings.geofile_import_failed
import com.github.kr328.clash.settings.geofile_imported
import com.github.kr328.clash.settings.geofile_unknown_db_format
import com.github.kr328.clash.settings.geofile_unknown_db_format_message
import com.github.kr328.clash.settings.model.OverrideValues
import com.github.kr328.clash.settings.vm.CoreSettingsViewModel
import com.github.kr328.clash.settings.vm.CoreSettingsViewModel.ImportType
import com.github.kr328.clash.ui.nav.TabbyNavDisplay
import com.github.kr328.clash.ui.nav.addIfNotLast
import com.github.kr328.clash.ui.nav.rememberNavBackStackBuilder
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

private sealed interface CoreSettingsRoute : NavKey {
  @Serializable data object Main : CoreSettingsRoute
}

@Composable
internal fun CoreSettingsScreen(
  modifier: Modifier = Modifier,
  viewModel: CoreSettingsViewModel = koinViewModel<CoreSettingsViewModel>(),
  onResetCompleted: () -> Unit,
) {
  @Suppress("ComposeViewModelForwarding") // The ViewModel is the effect key.
  LifecycleStartEffect(viewModel) {
    onStopOrDispose {
      viewModel.persist()
    }
  }

  val backStack = rememberNavBackStackBuilder { add(CoreSettingsRoute.Main) }
  var currentEditableTextListOnApply by remember {
    mutableStateOf<((List<String>?) -> Unit)?>(null)
  }

  TabbyNavDisplay(
    backStack = backStack,
    entryProvider =
      entryProvider {
        entry<CoreSettingsRoute.Main> {
          val scope = rememberCoroutineScope()
          val configuration by viewModel.configuration.collectAsStateWithLifecycle()
          val importResult by viewModel.importResult.collectAsStateWithLifecycle()
          val snackbarHostState = remember { SnackbarHostState() }
          val importedText = stringResource(Res.string.geofile_imported)
          val importFailedText = stringResource(Res.string.geofile_import_failed)
          var pendingImportType by remember { mutableStateOf<ImportType?>(null) }
          var showUnsupportedFormatDialog by remember { mutableStateOf(false) }
          var validExtensionsSummary by remember { mutableStateOf("") }
          var showResetConfirmDialog by remember { mutableStateOf(false) }

          LaunchedEffect(importResult) {
            when (val result = importResult) {
              Idle,
              InProgress -> Unit

              is Success -> {
                snackbarHostState.showSnackbar(message = importedText.format(result.displayName))
              }

              is UnsupportedFormat -> {
                validExtensionsSummary = result.summary
                showUnsupportedFormatDialog = true
              }

              Failed -> snackbarHostState.showSnackbar(message = importFailedText)
            }
          }

          val importLauncher =
            rememberLauncherForActivityResult(GetContent()) { uri ->
              val type = pendingImportType ?: return@rememberLauncherForActivityResult
              pendingImportType = null
              uri?.let { viewModel.importGeoFile(it.toString(), type) }
            }

          @Suppress("ComposeViewModelForwarding") // Exposes only CoreSettingsActions.
          CoreSettingsContent(
            configuration = configuration,
            actions = viewModel,
            snackbarHostState = snackbarHostState,
            modifier = modifier,
            showResetConfirmDialog = showResetConfirmDialog,
            onShowResetConfirmDialogChange = { showResetConfirmDialog = it },
            onResetConfirmed = {
              viewModel.resetOverride()
              onResetCompleted()
            },
            onImportGeoIp = {
              pendingImportType = GeoIp
              importLauncher.launch("*/*")
            },
            onImportGeoSite = {
              pendingImportType = GeoSite
              importLauncher.launch("*/*")
            },
            onImportCountry = {
              pendingImportType = Country
              importLauncher.launch("*/*")
            },
            onImportASN = {
              pendingImportType = ASN
              importLauncher.launch("*/*")
            },
            onOpenEditableTextList = { title, initialValues, onApply ->
              currentEditableTextListOnApply = onApply
              scope.launch {
                backStack.addIfNotLast(EditableTextList(getString(title), initialValues?.toSet()))
              }
            },
          )

          if (showUnsupportedFormatDialog) {
            AlertDialog(
              onDismissRequest = { showUnsupportedFormatDialog = false },
              title = { Text(stringResource(Res.string.geofile_unknown_db_format)) },
              text = {
                Text(
                  stringResource(
                    Res.string.geofile_unknown_db_format_message,
                    validExtensionsSummary,
                  ),
                )
              },
              confirmButton = {
                TextButton(onClick = { showUnsupportedFormatDialog = false }) {
                  Text(text = stringResource(CommonRes.string.ok))
                }
              },
            )
          }
        }
        editableTextSetScreenEntry(
          onDismiss = {
            currentEditableTextListOnApply = null
            backStack.removeLastOrNull()
          },
          onApply = { newValues ->
            currentEditableTextListOnApply?.invoke(newValues?.toList())
            currentEditableTextListOnApply = null
            backStack.removeLastOrNull()
          },
        )
      },
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun CoreSettingsContentPreview() {
  CoreSettingsContent(
    configuration = OverrideValues(),
    actions = object : CoreSettingsActions {},
    snackbarHostState = SnackbarHostState(),
    showResetConfirmDialog = false,
    onShowResetConfirmDialogChange = {},
    onResetConfirmed = {},
    onImportGeoIp = {},
    onImportGeoSite = {},
    onImportCountry = {},
    onImportASN = {},
    onOpenEditableTextList = { _, _, _ -> },
  )
}
