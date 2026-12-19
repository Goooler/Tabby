package com.github.kr328.clash.profile.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.kr328.clash.common.profiles
import com.github.kr328.clash.glue.util.toDateStr
import com.github.kr328.clash.profile.Res
import com.github.kr328.clash.profile.edit
import com.github.kr328.clash.profile.model.Profile
import com.github.kr328.clash.profile.vm.ProfilesViewModel
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun ProfilesScreen(
  onOpenCreate: () -> Unit,
  onOpenEdit: (Uuid) -> Unit,
  modifier: Modifier = Modifier,
  viewModel: ProfilesViewModel = koinViewModel<ProfilesViewModel>(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  val editText = stringResource(Res.string.edit)

  LaunchedEffect(viewModel) {
    viewModel.eventState.collect { event ->
      when (event) {
        OpenCreate -> onOpenCreate()
        is OpenEdit -> onOpenEdit(event.uuid)
        is ShowMessage -> {
          snackbarHostState.showSnackbar(message = event.message)
        }
        is ShowEditableMessage -> {
          val result =
            snackbarHostState.showSnackbar(
              message = event.message,
              actionLabel = editText,
              duration = SnackbarDuration.Long,
            )

          if (result == SnackbarResult.ActionPerformed) {
            onOpenEdit(event.uuid)
          }
        }
      }
    }
  }

  @Suppress("ComposeViewModelForwarding") // The ViewModel is the effect key.
  LifecycleStartEffect(viewModel) {
    viewModel.resume()
    onStopOrDispose { viewModel.pause() }
  }

  ProfilesContent(
    formatDate = Long::toDateStr,
    modifier = modifier,
    snackbarHostState = snackbarHostState,
    profiles = uiState.profiles,
    allUpdating = uiState.allUpdating,
    hasUpdatableProfile = uiState.hasUpdatableProfile,
    currentTime = uiState.currentTime,
    onUpdateAll = viewModel::onUpdateAll,
    onCreate = viewModel::onOpenCreate,
    onActivate = viewModel::onActivate,
    onUpdate = viewModel::onUpdate,
    onEdit = viewModel::onEdit,
    onDuplicate = viewModel::onDuplicate,
    onDelete = viewModel::onDelete,
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun ProfilesContentPreview() {
  ProfilesContent(
    formatDate = Long::toDateStr,
    snackbarHostState = SnackbarHostState(),
    profiles =
      listOf(
        Profile(
          uuid = Uuid.fromLongs(0, 0),
          name = "Main Profile",
          type = Url,
          source = "https://example.com/config.yaml",
          active = true,
          interval = 30.minutes.inWholeMilliseconds,
          upload = 512L * 1024 * 1024,
          download = 1024L * 1024 * 1024,
          total = 5L * 1024 * 1024 * 1024,
          expire = System.currentTimeMillis() + 3 * 24 * 60 * 60 * 1000,
          updatedAt = System.currentTimeMillis() - 30.minutes.inWholeMilliseconds,
          imported = true,
          pending = false,
        ),
        Profile(
          uuid = Uuid.fromLongs(0, 1),
          name = "Draft Profile",
          type = File,
          source = "",
          active = false,
          interval = 0,
          upload = 0,
          download = 0,
          total = 0,
          expire = 0,
          updatedAt = System.currentTimeMillis() - 5.minutes.inWholeMilliseconds,
          imported = false,
          pending = true,
        ),
      ),
    allUpdating = false,
    hasUpdatableProfile = true,
    currentTime = System.currentTimeMillis(),
    onUpdateAll = {},
    onCreate = {},
    onActivate = {},
    onUpdate = {},
    onEdit = {},
    onDuplicate = {},
    onDelete = {},
  )
}
