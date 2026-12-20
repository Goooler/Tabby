package com.github.kr328.clash.log.ui

import android.content.ClipData
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.kr328.clash.common.close
import com.github.kr328.clash.common.delete
import com.github.kr328.clash.core.model.LogLevel
import com.github.kr328.clash.glue.util.format
import com.github.kr328.clash.log.Res
import com.github.kr328.clash.log.copied
import com.github.kr328.clash.log.invalid_log_file
import com.github.kr328.clash.log.model.LogEntry
import com.github.kr328.clash.log.vm.LogcatViewModel
import com.github.kr328.clash.ui.component.ModelProgressBarDialog
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import java.util.Date
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun LogcatScreen(
  fileName: String?,
  onOpenLogs: () -> Unit,
  onInvalidFile: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: LogcatViewModel = koinViewModel<LogcatViewModel>(),
) {
  val clipboard = LocalClipboard.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val listState = rememberLazyListState()
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val messageCopied = stringResource(Res.string.copied)
  val invalidFileTip = stringResource(Res.string.invalid_log_file)

  val exportLauncher =
    rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
      viewModel.exportTo(uri?.toString())
    }

  LaunchedEffect(fileName, viewModel) { viewModel.init(fileName) }

  LaunchedEffect(viewModel) {
    viewModel.eventState.collect { event ->
      when (event) {
        Close -> onClose()
        InvalidFile -> {
          snackbarHostState.showSnackbar(message = invalidFileTip)
          onInvalidFile()
        }
        OpenLogs -> onOpenLogs()
        is RequestExport -> exportLauncher.launch(event.fileName)
        is ShowMessage -> {
          snackbarHostState.showSnackbar(message = event.message, withDismissAction = true)
        }
      }
    }
  }

  LaunchedEffect(listState, uiState.streaming) {
    if (!uiState.streaming) return@LaunchedEffect

    snapshotFlow { uiState.messages.size }
      .collect { size ->
        if (size > 0 && listState.isBottom) {
          listState.animateScrollToItem(size - 1)
        }
      }
  }

  @Suppress("ComposeViewModelForwarding") // The ViewModel is the effect key.
  LifecycleStartEffect(viewModel) {
    viewModel.resumePolling()
    onStopOrDispose {
      viewModel.pausePolling()
    }
  }

  val context = LocalContext.current
  LogcatContent(
    formatTime = { Date(it).format(context, includeDate = false) },
    modifier = modifier,
    streaming = uiState.streaming,
    messages = uiState.messages,
    listState = listState,
    snackbarHostState = snackbarHostState,
    onClose = viewModel::close,
    onDelete = viewModel::delete,
    onExport = viewModel::requestExport,
    onCopyMessage = { message ->
      scope.launch {
        val clipEntry = ClipData.newPlainText("log_message", message.message).toClipEntry()
        clipboard.setClipEntry(clipEntry)
        snackbarHostState.showSnackbar(message = messageCopied, withDismissAction = true)
      }
    },
  )

  ModelProgressBarDialog(
    visible = uiState.exportProgress.visible,
    isIndeterminate = uiState.exportProgress.isIndeterminate,
    text = uiState.exportProgress.text,
    progress = uiState.exportProgress.progress,
    max = uiState.exportProgress.max,
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun LogcatContentPreview() {
  val context = LocalContext.current
  LogcatContent(
    formatTime = { Date(it).format(context, includeDate = false) },
    streaming = false,
    messages =
      listOf(
        LogEntry(LogLevel.Info, "Tabby started successfully", 1710000000000),
        LogEntry(LogLevel.Warning, "Proxy group fallback in use", 1710000005000),
        LogEntry(LogLevel.Error, "Connection timeout to upstream", 1710000010000),
      ),
    listState = rememberLazyListState(),
    snackbarHostState = SnackbarHostState(),
    onClose = {},
    onDelete = {},
    onExport = {},
    onCopyMessage = {},
  )
}
