package com.github.kr328.clash.profile.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.new_profile
import com.github.kr328.clash.common.unknown
import com.github.kr328.clash.profile.Res
import com.github.kr328.clash.profile.import_from_qr_exception
import com.github.kr328.clash.profile.import_from_qr_no_permission
import com.github.kr328.clash.profile.model.Profile
import com.github.kr328.clash.profile.model.ProfileProvider
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

internal fun interface ProfileSources {
  suspend fun load(): List<ProfileProvider>
}

internal class NewProfileViewModel(
  private val repository: ProfileRepository,
  private val sources: ProfileSources,
) : ViewModel() {
  val uiState: StateFlow<UiState>
    field = MutableStateFlow(UiState())

  val eventState: SharedFlow<EventState>
    field = MutableSharedFlow(extraBufferCapacity = 64)

  init {
    loadProviders()
  }

  fun onCreate(provider: ProfileProvider) {
    when (provider) {
      QR -> eventState.tryEmit(EventState.LaunchQRScanner)
      is External -> eventState.tryEmit(EventState.LaunchExternalProvider(provider.id))
      File -> createProfile(File)
      Url -> createProfile(Url)
    }
  }

  fun onDetail(provider: ProfileProvider.External) {
    eventState.tryEmit(EventState.OpenAppSettings(provider.id))
  }

  fun onExternalProviderResult(uri: String, name: String?) =
    createProfile(Profile.Type.External, name, uri)

  fun onQrUrl(url: String) = createProfile(Profile.Type.Url, source = url)

  fun onQrError(permissionMissing: Boolean) {
    viewModelScope.launch {
      val message =
        if (permissionMissing) Res.string.import_from_qr_no_permission
        else Res.string.import_from_qr_exception
      eventState.tryEmit(EventState.ShowMessage(getString(message)))
    }
  }

  private fun createProfile(type: Profile.Type, name: String? = null, source: String = "") {
    viewModelScope.launch {
      try {
        val uuid = repository.create(type, name ?: getString(CommonRes.string.new_profile), source)
        eventState.tryEmit(EventState.LaunchProperties(uuid))
      } catch (e: Exception) {
        Logger.e("Create profile failed: ${e.message}", e)
        eventState.tryEmit(EventState.ShowMessage(e.message ?: getString(CommonRes.string.unknown)))
      }
    }
  }

  private fun loadProviders() {
    viewModelScope.launch {
      val providers = sources.load()
      uiState.update { it.copy(providers = providers) }
    }
  }

  data class UiState(val providers: List<ProfileProvider> = emptyList())

  sealed interface EventState {
    data object LaunchQRScanner : EventState

    data class LaunchExternalProvider(val id: String) : EventState

    data class LaunchProperties(val uuid: Uuid) : EventState

    data class OpenAppSettings(val id: String) : EventState

    data class ShowMessage(val message: String) : EventState

    data object Finish : EventState
  }
}
