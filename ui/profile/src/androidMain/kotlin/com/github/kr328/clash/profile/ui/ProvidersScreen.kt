package com.github.kr328.clash.profile.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.kr328.clash.common.providers
import com.github.kr328.clash.profile.model.Provider
import com.github.kr328.clash.profile.vm.ProvidersViewModel
import com.github.kr328.clash.profile.vm.ProvidersViewModel.UiState.ProviderItemState
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun ProvidersScreen(
  modifier: Modifier = Modifier,
  viewModel: ProvidersViewModel = koinViewModel<ProvidersViewModel>(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(viewModel) {
    viewModel.eventState.collect { event ->
      when (event) {
        is ShowMessage -> {
          snackbarHostState.showSnackbar(message = event.message)
        }
      }
    }
  }

  @Suppress("ComposeViewModelForwarding") // The ViewModel is the effect key.
  LifecycleStartEffect(viewModel) {
    viewModel.resume()
    onStopOrDispose { viewModel.pause() }
  }

  ProvidersContent(
    modifier = modifier,
    snackbarHostState = snackbarHostState,
    providers = uiState.providers,
    currentTime = uiState.currentTime,
    onUpdateAll = viewModel::onUpdateAll,
    onUpdate = { _, provider -> viewModel.onUpdate(provider) },
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun ProvidersContentPreview() {
  ProvidersContent(
    snackbarHostState = SnackbarHostState(),
    providers =
      listOf(
        ProviderItemState(
          provider =
            Provider(
              name = "Proxy Provider",
              type = Proxy,
              vehicleType = HTTP,
              updatedAt = System.currentTimeMillis() - 10 * 60 * 1000,
            ),
          updatedAt = System.currentTimeMillis() - 10 * 60 * 1000,
          updating = false,
        ),
        ProviderItemState(
          provider =
            Provider(
              name = "Inline Rules",
              type = Rule,
              vehicleType = Inline,
              updatedAt = System.currentTimeMillis() - 60 * 60 * 1000,
            ),
          updatedAt = System.currentTimeMillis() - 60 * 60 * 1000,
          updating = false,
        ),
      ),
    currentTime = System.currentTimeMillis(),
    onUpdateAll = {},
    onUpdate = { _, _ -> },
  )
}
