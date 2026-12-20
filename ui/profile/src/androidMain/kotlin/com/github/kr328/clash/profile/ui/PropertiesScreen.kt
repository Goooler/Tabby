package com.github.kr328.clash.profile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.kr328.clash.common.name
import com.github.kr328.clash.profile.Res
import com.github.kr328.clash.profile.model.Profile
import com.github.kr328.clash.profile.tips_properties
import com.github.kr328.clash.profile.vm.PropertiesViewModel
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun PropertiesScreen(
  uuid: Uuid,
  onBrowseFiles: (Uuid) -> Unit,
  onFinish: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
  viewModel: PropertiesViewModel = koinViewModel<PropertiesViewModel>(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(uuid) { viewModel.init(uuid = uuid) }

  LaunchedEffect(viewModel) {
    viewModel.eventState.collect { event ->
      when (event) {
        is Finish -> onFinish(event.success)
        is BrowseFiles -> onBrowseFiles(event.uuid)
        is ShowMessage -> {
          snackbarHostState.showSnackbar(message = event.message)
        }
      }
    }
  }

  @Suppress("ComposeViewModelForwarding") // The ViewModel is the effect key.
  LifecycleStartEffect(viewModel) {
    onStopOrDispose {
      viewModel.persist()
    }
  }

  val profile = uiState.profile
  if (profile != null) {
    PropertiesContent(
      tips = AnnotatedString.fromHtml(stringResource(Res.string.tips_properties)),
      handleBack = { BackHandler(onBack = it) },
      modifier = modifier,
      snackbarHostState = snackbarHostState,
      profile = profile,
      processing = uiState.processing,
      progressState = uiState.progress,
      hasUnsavedChanges = uiState.hasUnsavedChanges,
      onBrowseFiles = viewModel::onBrowseFiles,
      onCommit = viewModel::onCommit,
      onRequestClose = viewModel::onRequestClose,
      onNameChanged = viewModel::onNameChanged,
      onUrlChanged = viewModel::onUrlChanged,
      onIntervalChanged = viewModel::onIntervalChanged,
    )
  }
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun PropertiesContentPreview() {
  PropertiesContent(
    tips = AnnotatedString.fromHtml(stringResource(Res.string.tips_properties)),
    handleBack = { BackHandler(onBack = it) },
    snackbarHostState = SnackbarHostState(),
    profile =
      Profile(
        uuid = Uuid.fromLongs(0, 0),
        name = "Example Profile",
        type = Url,
        source = "https://example.com/config.yaml",
        active = false,
        interval = 60.minutes.inWholeMilliseconds,
        upload = 0,
        download = 0,
        total = 0,
        expire = 0,
        updatedAt = 0,
        imported = false,
        pending = false,
      ),
    processing = false,
    progressState = PropertiesViewModel.ProgressState(),
    hasUnsavedChanges = false,
    onBrowseFiles = {},
    onCommit = {},
    onRequestClose = {},
    onNameChanged = {},
    onUrlChanged = {},
    onIntervalChanged = {},
  )
}
