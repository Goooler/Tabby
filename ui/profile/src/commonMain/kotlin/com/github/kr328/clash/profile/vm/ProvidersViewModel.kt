package com.github.kr328.clash.profile.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.github.kr328.clash.profile.Res
import com.github.kr328.clash.profile.format_update_provider_failure
import com.github.kr328.clash.profile.model.Provider
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

internal interface ProviderRepository {
  val profileLoaded: Flow<Unit>

  suspend fun list(): List<Provider>

  suspend fun update(provider: Provider)
}

internal class ProvidersViewModel(private val repository: ProviderRepository) : ViewModel() {
  private var elapsedJob: Job? = null
  private var fetchJob: Job? = null

  val uiState: StateFlow<UiState>
    field = MutableStateFlow(UiState())

  val eventState: SharedFlow<EventState>
    field = MutableSharedFlow(extraBufferCapacity = 64)

  init {
    viewModelScope.launch {
      repository.profileLoaded.collect { fetch() }
    }
  }

  fun resume() {
    startElapsedTicker()
    fetch()
  }

  fun pause() {
    elapsedJob?.cancel()
    elapsedJob = null
  }

  fun onUpdateAll() {
    uiState.value.providers.forEach { state ->
      if (state.updating || state.provider.vehicleType == Inline) return@forEach
      onUpdate(state.provider)
    }
  }

  fun onUpdate(provider: Provider) {
    updateProviderState(provider) { it.copy(updating = true) }

    viewModelScope.launch {
      try {
        repository.update(provider)
        updateProviderState(provider) {
          it.copy(updating = false, updatedAt = Clock.System.now().toEpochMilliseconds())
        }
      } catch (e: Exception) {
        Logger.e("Update provider ${provider.name} failed: ${e.message}", e)
        updateProviderState(provider) { it.copy(updating = false) }
        val errorMessage = e.message ?: e.toString()
        eventState.tryEmit(
          EventState.ShowMessage(
            getString(
              Res.string.format_update_provider_failure,
              provider.name,
              errorMessage,
            ),
          ),
        )
      }
    }
  }

  private fun providerKey(provider: Provider): String {
    return "${provider.type}-${provider.name}"
  }

  private fun updateProviderState(
    provider: Provider,
    transform: (UiState.ProviderItemState) -> UiState.ProviderItemState,
  ) {
    val key = providerKey(provider)

    uiState.update { current ->
      current.copy(
        providers =
          current.providers.map { state ->
            if (providerKey(state.provider) == key) transform(state) else state
          },
      )
    }
  }

  fun fetch() {
    fetchJob?.cancel()
    fetchJob = viewModelScope.launch {
      val providers = repository.list()
      uiState.update { current ->
        val existingMap = current.providers.associateBy { providerKey(it.provider) }
        val newStates = providers.map { provider ->
          val key = providerKey(provider)
          existingMap[key]?.let { existing ->
            existing.copy(
              provider = provider,
              updatedAt =
                if (existing.updating) existing.updatedAt
                else maxOf(existing.updatedAt, provider.updatedAt),
            )
          }
            ?: UiState.ProviderItemState(
              provider = provider,
              updatedAt = provider.updatedAt,
              updating = false,
            )
        }
        current.copy(providers = newStates)
      }
    }
  }

  private fun startElapsedTicker() {
    if (elapsedJob?.isActive == true) return
    elapsedJob = viewModelScope.launch {
      while (isActive) {
        delay(1.minutes)
        uiState.update { it.copy(currentTime = Clock.System.now().toEpochMilliseconds()) }
      }
    }
  }

  data class UiState(
    val providers: List<ProviderItemState> = emptyList(),
    val currentTime: Long = Clock.System.now().toEpochMilliseconds(),
  ) {
    data class ProviderItemState(val provider: Provider, val updatedAt: Long, val updating: Boolean)
  }

  sealed interface EventState {
    data class ShowMessage(val message: String) : EventState
  }
}
