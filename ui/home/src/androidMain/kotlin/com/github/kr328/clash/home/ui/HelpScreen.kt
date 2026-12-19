package com.github.kr328.clash.home.ui

import android.content.ClipData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.kr328.clash.glue.util.openLink
import com.github.kr328.clash.home.Res
import com.github.kr328.clash.home.open
import com.github.kr328.clash.home.tips_help
import com.github.kr328.clash.home.update_available
import com.github.kr328.clash.home.vm.HelpViewModel
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun HelpScreen(modifier: Modifier = Modifier, viewModel: HelpViewModel = koinViewModel()) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  val context = LocalContext.current
  val clipboard = LocalClipboard.current
  val updateAvailableText = stringResource(Res.string.update_available)
  val openActionText = stringResource(Res.string.open)

  LaunchedEffect(viewModel) {
    viewModel.eventState.collect { event ->
      when (event) {
        is ShowMessage -> {
          snackbarHostState.showSnackbar(message = event.message)
        }
        is UpdateAvailable -> {
          val result =
            snackbarHostState.showSnackbar(
              message = updateAvailableText,
              actionLabel = openActionText,
              duration = SnackbarDuration.Long,
            )
          if (result == SnackbarResult.ActionPerformed) {
            context.openLink(event.releasesUrl)
          }
        }
      }
    }
  }

  HelpContent(
    tips = AnnotatedString.fromHtml(stringResource(Res.string.tips_help)),
    modifier = modifier,
    uiState = uiState,
    snackbarHostState = snackbarHostState,
    copyVersion = { clipboard.setClipEntry(ClipData.newPlainText("version", it).toClipEntry()) },
    onOpenLink = { url -> context.openLink(url) },
    onCheckForUpdates = viewModel::checkForUpdates,
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun HelpContentPreview() {
  HelpContent(
    tips = AnnotatedString.fromHtml(stringResource(Res.string.tips_help)),
    copyVersion = {},
    uiState = HelpViewModel.UiState(),
    onOpenLink = {},
    onCheckForUpdates = {},
  )
}
