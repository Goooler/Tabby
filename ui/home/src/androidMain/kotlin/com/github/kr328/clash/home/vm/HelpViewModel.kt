package com.github.kr328.clash.home.vm

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.di.AppInfoProvider
import com.github.kr328.clash.glue.util.TABBY_RELEASES_LATEST
import com.github.kr328.clash.glue.util.withCore
import com.github.kr328.clash.home.Res
import com.github.kr328.clash.home.already_up_to_date
import com.github.kr328.clash.home.api.HelpApi
import com.github.kr328.clash.home.check_update_failed
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.swiftzer.semver.SemVer
import org.jetbrains.compose.resources.getString

internal class HelpViewModel(
  private val application: Application,
  private val appInfoProvider: AppInfoProvider,
) : ViewModel() {
  private val api = HelpApi()

  val uiState: StateFlow<UiState>
    field = MutableStateFlow(UiState())

  val eventState: SharedFlow<EventState>
    field = MutableSharedFlow(extraBufferCapacity = 64)

  init {
    loadVersionInfo()
  }

  fun checkForUpdates() {
    if (uiState.value.checkingForUpdates) return

    viewModelScope.launch {
      uiState.update { it.copy(checkingForUpdates = true) }
      try {
        val latestTag = api.getLatestRelease()

        if (latestTag == null) {
          eventState.tryEmit(EventState.ShowMessage(getString(Res.string.check_update_failed)))
          return@launch
        }

        val localVersion =
          application.packageManager.getPackageInfo(application.packageName, 0).versionName ?: ""
        if (SemVer.parse(latestTag) > SemVer.parse(localVersion)) {
          eventState.tryEmit(EventState.UpdateAvailable(TABBY_RELEASES_LATEST))
        } else {
          eventState.tryEmit(EventState.ShowMessage(getString(Res.string.already_up_to_date)))
        }
      } catch (e: Exception) {
        Logger.e("Check for updates failed: ${e.message}", e)
        eventState.tryEmit(EventState.ShowMessage(getString(Res.string.check_update_failed)))
      } finally {
        uiState.update { it.copy(checkingForUpdates = false) }
      }
    }
  }

  private fun loadVersionInfo() {
    viewModelScope.launch {
      val appVersion =
        withContext(Dispatchers.IO) {
          val pkgInfo = application.packageManager.getPackageInfo(application.packageName, 0)
          "${pkgInfo.versionName} - ${appInfoProvider.buildCommit}"
        }
      uiState.update { it.copy(appVersion = appVersion) }
      val coreVersion =
        try {
          withTimeoutOrNull(10.seconds) { withCore { queryCoreVersion() } }
        } catch (e: Exception) {
          currentCoroutineContext().ensureActive()
          Logger.w("Failed to query Concord version", e)
          null
        }
      uiState.update { it.copy(coreVersion = coreVersion.orEmpty().ifBlank { "—" }) }
    }
  }

  data class UiState(
    val checkingForUpdates: Boolean = false,
    val appVersion: String = "",
    val coreVersion: String = "",
  )

  sealed interface EventState {
    data class ShowMessage(val message: String) : EventState

    data class UpdateAvailable(val releasesUrl: String) : EventState
  }
}
