package com.github.kr328.clash.profile.ui

import android.app.Activity.RESULT_OK
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.PreviewWrapper
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.profile.model.ProfileProvider
import com.github.kr328.clash.profile.vm.NewProfileViewModel
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper
import io.github.g00fy2.quickie.ScanQRCode
import kotlin.uuid.Uuid
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun NewProfileScreen(
  onProperties: (Uuid) -> Unit,
  onFinish: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: NewProfileViewModel = koinViewModel(),
) {
  val context = LocalContext.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  val qrLauncher =
    rememberLauncherForActivityResult(ScanQRCode()) { result ->
      when (result) {
        is QRSuccess ->
          viewModel.onQrUrl(
            result.content.rawValue ?: result.content.rawBytes?.decodeToString().orEmpty(),
          )
        QRUserCanceled -> Unit
        QRMissingPermission -> viewModel.onQrError(true)
        is QRError -> viewModel.onQrError(false)
      }
    }

  val externalProviderLauncher =
    rememberLauncherForActivityResult(StartActivityForResult()) { result ->
      if (result.resultCode == RESULT_OK) {
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        val name = result.data?.getStringExtra(Intents.EXTRA_NAME)
        viewModel.onExternalProviderResult(uri.toString(), name)
      }
    }

  LaunchedEffect(viewModel) {
    viewModel.eventState.collect { event ->
      when (event) {
        Finish -> onFinish()
        LaunchQRScanner -> qrLauncher.launch(null)
        is LaunchExternalProvider -> {
          externalProviderLauncher.launch(
            Intent(Intents.ACTION_PROVIDE_URL)
              .setComponent(ComponentName.unflattenFromString(event.id) ?: return@collect),
          )
        }
        is LaunchProperties -> onProperties(event.uuid)
        is OpenAppSettings -> {
          context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
              .setData(
                Uri.fromParts(
                  "package",
                  ComponentName.unflattenFromString(event.id)?.packageName ?: return@collect,
                  null,
                ),
              ),
          )
        }
        is ShowMessage -> {
          snackbarHostState.showSnackbar(message = event.message)
        }
      }
    }
  }

  NewProfileContent(
    modifier = modifier,
    snackbarHostState = snackbarHostState,
    providers = uiState.providers,
    onCreate = viewModel::onCreate,
    onDetail = viewModel::onDetail,
  )
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun NewProfileContentPreview() {
  val providers =
    listOf(
      ProfileProvider.File,
      ProfileProvider.Url,
      ProfileProvider.QR,
      ProfileProvider.External(
        name = "External Provider",
        summary = "Import from external app",
        icon = null,
        id = "preview",
      ),
    )

  NewProfileContent(
    snackbarHostState = SnackbarHostState(),
    providers = providers,
    onCreate = {},
    onDetail = {},
  )
}
