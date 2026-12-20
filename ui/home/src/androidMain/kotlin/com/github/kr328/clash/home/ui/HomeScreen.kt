package com.github.kr328.clash.home.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.profiles
import com.github.kr328.clash.glue.util.startProxyService
import com.github.kr328.clash.home.Res
import com.github.kr328.clash.home.no_profile_selected
import com.github.kr328.clash.home.vm.HomeViewModel
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun HomeScreen(
  onOpenProxy: () -> Unit,
  onOpenProfiles: () -> Unit,
  onOpenProviders: () -> Unit,
  onOpenLogs: () -> Unit,
  onOpenSettings: () -> Unit,
  onOpenHelp: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: HomeViewModel = koinViewModel<HomeViewModel>(),
) {
  val trafficBlocked by viewModel.trafficBlocked.collectAsStateWithLifecycle()
  val coreRunning by viewModel.coreRunning.collectAsStateWithLifecycle()
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  val noProfileText = stringResource(Res.string.no_profile_selected)
  val profilesActionText = stringResource(CommonRes.string.profiles)

  val application = LocalContext.current.applicationContext
  fun startService(requestPermission: (Intent) -> Unit) {
    try {
      application.startProxyService()?.let(requestPermission)
    } catch (e: Exception) {
      Logger.e("Failed to start the Concord service: ${e.message}", e)
      viewModel.onStartFailed()
    }
  }
  val vpnLauncher =
    rememberLauncherForActivityResult(StartActivityForResult()) { result ->
      when (result.resultCode) {
        Activity.RESULT_OK -> startService { viewModel.onStartCancelled() }
        else -> viewModel.onStartCancelled()
      }
    }

  LaunchedEffect(viewModel) {
    viewModel.eventState.collect { event ->
      when (event) {
        StartService -> startService { vpnLauncher.launch(it) }
        ShowNoProfileMessage ->
          launch {
            val result =
              snackbarHostState.showSnackbar(
                message = noProfileText,
                actionLabel = profilesActionText,
                duration = SnackbarDuration.Long,
              )

            if (result == SnackbarResult.ActionPerformed) onOpenProfiles()
          }
        is ShowMessage ->
          launch {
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

  HomeContent(
    modifier = modifier,
    snackbarHostState = snackbarHostState,
    coreRunning = coreRunning,
    trafficBlocked = trafficBlocked,
    forwarded = uiState.forwarded,
    mode = uiState.mode,
    configuration = uiState.configuration,
    profileName = uiState.profileName,
    hasProviders = uiState.hasProviders,
    isTransitioning = uiState.isTransitioning,
    onToggleStatus = viewModel::toggleStatus,
    onOpenProxy = onOpenProxy,
    onOpenProfiles = onOpenProfiles,
    onOpenProviders = onOpenProviders,
    onOpenLogs = onOpenLogs,
    onOpenSettings = onOpenSettings,
    onOpenHelp = onOpenHelp,
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun HomeContentRunningPreview() {
  HomeContent(
    snackbarHostState = SnackbarHostState(),
    coreRunning = true,
    forwarded = "1.23 GB",
    mode = "Rule",
    profileName = "My Profile",
    hasProviders = true,
    isTransitioning = false,
    onToggleStatus = {},
    onOpenProxy = {},
    onOpenProfiles = {},
    onOpenProviders = {},
    onOpenLogs = {},
    onOpenSettings = {},
    onOpenHelp = {},
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun HomeContentStoppedPreview() {
  HomeContent(
    snackbarHostState = SnackbarHostState(),
    coreRunning = false,
    forwarded = null,
    mode = null,
    profileName = null,
    hasProviders = false,
    isTransitioning = false,
    onToggleStatus = {},
    onOpenProxy = {},
    onOpenProfiles = {},
    onOpenProviders = {},
    onOpenLogs = {},
    onOpenSettings = {},
    onOpenHelp = {},
  )
}
