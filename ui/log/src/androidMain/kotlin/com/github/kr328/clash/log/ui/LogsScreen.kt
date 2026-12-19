package com.github.kr328.clash.log.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.cancel
import com.github.kr328.clash.common.logs
import com.github.kr328.clash.common.ok
import com.github.kr328.clash.glue.util.format
import com.github.kr328.clash.log.Res
import com.github.kr328.clash.log.delete_all_logs
import com.github.kr328.clash.log.delete_all_logs_warn
import com.github.kr328.clash.log.model.LogFile
import com.github.kr328.clash.log.vm.LogsViewModel
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import java.util.Date
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun LogsScreen(
  onStartLogcat: () -> Unit,
  onOpenFile: (LogFile) -> Unit,
  modifier: Modifier = Modifier,
  viewModel: LogsViewModel = koinViewModel(),
) {
  var showDeleteAllDialog by remember { mutableStateOf(false) }
  if (showDeleteAllDialog) {
    AlertDialog(
      onDismissRequest = { showDeleteAllDialog = false },
      title = { Text(text = stringResource(Res.string.delete_all_logs)) },
      text = { Text(text = stringResource(Res.string.delete_all_logs_warn)) },
      confirmButton = {
        TextButton(
          onClick = {
            showDeleteAllDialog = false
            viewModel.deleteAll()
          },
        ) {
          Text(text = stringResource(CommonRes.string.ok))
        }
      },
      dismissButton = {
        TextButton(onClick = { showDeleteAllDialog = false }) {
          Text(text = stringResource(CommonRes.string.cancel))
        }
      },
    )
  }

  val logs by viewModel.logFiles.collectAsStateWithLifecycle()

  val context = LocalContext.current
  LogsContent(
    formatDate = { Date(it).format(context) },
    modifier = modifier,
    logs = logs,
    onDeleteAllConfirm = { showDeleteAllDialog = true },
    onStartLogcat = onStartLogcat,
    onOpenFile = onOpenFile,
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun LogsScreenPreview() {
  val context = LocalContext.current
  LogsContent(
    formatDate = { Date(it).format(context) },
    logs =
      listOf(
        LogFile("concord-1710000000000.log", 1710000000000),
        LogFile("concord-1710000000001.log", 1710000000001),
      ),
    onDeleteAllConfirm = {},
    onStartLogcat = {},
    onOpenFile = {},
  )
}
