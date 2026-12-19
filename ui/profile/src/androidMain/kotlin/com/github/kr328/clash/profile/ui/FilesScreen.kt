package com.github.kr328.clash.profile.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.kr328.clash.common.model.ConfigFile
import com.github.kr328.clash.common.util.grantPermissions
import com.github.kr328.clash.profile.vm.FilesViewModel
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import kotlin.uuid.Uuid
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun FilesScreen(
  uuid: Uuid,
  modifier: Modifier = Modifier,
  viewModel: FilesViewModel = koinViewModel<FilesViewModel>(),
  onFinish: () -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  var pendingImportTarget by remember { mutableStateOf<ConfigFile?>(null) }
  var pendingExportSource by remember { mutableStateOf<ConfigFile?>(null) }

  val openFileLauncher = rememberLauncherForActivityResult(StartActivityForResult()) {}

  val importLauncher =
    rememberLauncherForActivityResult(GetContent()) { uri ->
      viewModel.onImportResult(uri?.toString(), pendingImportTarget)
      pendingImportTarget = null
    }

  val exportLauncher =
    rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
      viewModel.onExportResult(uri?.toString(), pendingExportSource)
      pendingExportSource = null
    }

  LaunchedEffect(uuid) { viewModel.init(uuid = uuid) }

  LaunchedEffect(viewModel) {
    viewModel.eventState.collect { event ->
      when (event) {
        Finish -> {
          onFinish()
        }
        is OpenFile -> {
          openFileLauncher.launch(
            Intent(Intent.ACTION_VIEW)
              .setDataAndType(android.net.Uri.parse(event.uri), "text/plain")
              .grantPermissions(),
          )
        }
        is RequestImport -> {
          pendingImportTarget = event.targetConfigFile
          importLauncher.launch("*/*")
        }
        is RequestExport -> {
          pendingExportSource = event.sourceConfigFile
          exportLauncher.launch(event.sourceConfigFile.name)
        }
        is ShowMessage -> {
          snackbarHostState.showSnackbar(message = event.message)
        }
      }
    }
  }

  @Suppress("ComposeViewModelForwarding") // The ViewModel is the effect key.
  LifecycleStartEffect(viewModel) {
    viewModel.resume()
    onStopOrDispose {}
  }

  BackHandler(onBack = viewModel::onBack)
  FilesContent(
    modifier = modifier,
    snackbarHostState = snackbarHostState,
    uiState = uiState,
    onBack = viewModel::onBack,
    onOpen = viewModel::onOpen,
    onNew = { viewModel.onRequestImport(null) },
    onImport = { viewModel.onRequestImport(it) },
    onExport = { viewModel.onRequestExport(it) },
    onRename = viewModel::onRename,
    onDelete = viewModel::onDelete,
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun FilesContentPreview() {
  FilesContent(
    snackbarHostState = SnackbarHostState(),
    uiState =
      FilesViewModel.UiState(
        configFiles =
          listOf(
            ConfigFile("1", "config.yaml", 1024, System.currentTimeMillis() - 60_000, false),
            ConfigFile("2", "scripts", 0, System.currentTimeMillis() - 3_600_000, true),
          ),
        currentInBaseDir = true,
        configurationEditable = false,
      ),
    onBack = {},
    onOpen = {},
    onNew = {},
    onImport = {},
    onExport = {},
    onRename = { _, _ -> },
    onDelete = {},
  )
}
