package com.github.kr328.clash.home.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.unable_to_start_vpn
import kotlin.time.Duration.Companion.seconds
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

internal data class RuntimeChange(val stopReason: String? = null)

internal data class Warning(
  val quarantined: Boolean,
  val subjectName: String?,
  val path: String,
  val message: String,
  val code: String?,
)

internal data class ProfileWarnings(
  val warnings: List<Warning> = emptyList(),
  val ignoredSettings: List<String> = emptyList(),
) {
  val hasWarnings
    get() = warnings.isNotEmpty() || ignoredSettings.isNotEmpty()
}

internal class HomeViewModel(private val dependencies: Dependencies) : ViewModel() {
  private var trafficPollingJob: Job? = null
  private var fetchJob: Job? = null
  private var transitionTimeoutJob: Job? = null
  private var lastCoreRunning: Boolean? = null

  val coreRunning: StateFlow<Boolean> = dependencies.coreRunning
  val trafficBlocked = dependencies.trafficBlocked

  val uiState: StateFlow<UiState>
    field = MutableStateFlow(UiState())

  val eventState: SharedFlow<EventState>
    field = MutableSharedFlow(extraBufferCapacity = 64)

  init {
    viewModelScope.launch {
      dependencies.coreRunning.collect { running ->
        val last = lastCoreRunning
        lastCoreRunning = running
        if (last != null && last != running) {
          uiState.update { it.copy(isTransitioning = false) }
          cancelTransitionTimeout()
        }
      }
    }
    viewModelScope.launch {
      dependencies.events.collect { change ->
        change.stopReason?.let { eventState.tryEmit(EventState.ShowMessage(it)) }
        fetch()
      }
    }
    viewModelScope.launch {
      dependencies.profileLoaded.collect { loaded ->
        if (loaded) fetch() else clearRuntimeState()
      }
    }
    fetch()
  }

  fun resume() {
    if (coreRunning.value && dependencies.profileLoaded.value) fetch()
    startTrafficPolling()
  }

  fun pause() {
    trafficPollingJob?.cancel()
    trafficPollingJob = null
  }

  fun toggleStatus() {
    if (uiState.value.isTransitioning) return

    uiState.update { it.copy(isTransitioning = true) }
    startTransitionTimeout()

    when (coreRunning.value) {
      true -> dependencies.stopProxyService()
      false -> startCore()
    }
  }

  fun onStartCancelled() {
    uiState.update { it.copy(isTransitioning = false) }
    cancelTransitionTimeout()
  }

  fun fetch() {
    fetchJob?.cancel()
    fetchJob = viewModelScope.launch {
      val profileName = dependencies.queryActiveProfileName()

      if (!coreRunning.value || !dependencies.profileLoaded.value) {
        uiState.update {
          it.copy(
            mode = null,
            hasProviders = false,
            configuration = ProfileWarnings(),
            profileName = profileName,
          )
        }
        return@launch
      }

      val mode = dependencies.queryModeText()
      val hasProviders = dependencies.queryHasProviders()
      val configuration = dependencies.queryConfiguration()

      if (!coreRunning.value || !dependencies.profileLoaded.value) {
        uiState.update {
          it.copy(
            mode = null,
            hasProviders = false,
            configuration = ProfileWarnings(),
            profileName = profileName,
          )
        }
        return@launch
      }

      uiState.update {
        it.copy(
          mode = mode,
          hasProviders = hasProviders,
          configuration = configuration,
          profileName = profileName,
        )
      }
    }
  }

  private fun clearRuntimeState() {
    uiState.update {
      it.copy(
        mode = null,
        hasProviders = false,
        configuration = ProfileWarnings(),
      )
    }
  }

  private fun startTrafficPolling() {
    if (trafficPollingJob?.isActive == true) return
    trafficPollingJob = viewModelScope.launch {
      while (isActive) {
        delay(1.seconds)
        if (coreRunning.value && !trafficBlocked.value) {
          val total = dependencies.queryTrafficTotal()
          uiState.update { it.copy(forwarded = total) }
        }
      }
    }
  }

  private fun startCore() {
    viewModelScope.launch {
      if (!dependencies.hasImportedActiveProfile()) {
        eventState.tryEmit(EventState.ShowNoProfileMessage)
        uiState.update { it.copy(isTransitioning = false) }
        cancelTransitionTimeout()
        return@launch
      }

      eventState.emit(EventState.StartService)
    }
  }

  fun onStartFailed() {
    onStartCancelled()
    viewModelScope.launch {
      eventState.emit(EventState.ShowMessage(getString(CommonRes.string.unable_to_start_vpn)))
    }
  }

  private fun startTransitionTimeout() {
    transitionTimeoutJob?.cancel()
    transitionTimeoutJob = viewModelScope.launch {
      delay(10.seconds)
      uiState.update { it.copy(isTransitioning = false) }
    }
  }

  private fun cancelTransitionTimeout() {
    transitionTimeoutJob?.cancel()
    transitionTimeoutJob = null
  }

  data class UiState(
    val forwarded: String? = null,
    val mode: String? = null,
    val profileName: String? = null,
    val hasProviders: Boolean = false,
    val configuration: ProfileWarnings = ProfileWarnings(),
    val isTransitioning: Boolean = false,
  )

  sealed interface EventState {
    data object StartService : EventState

    data object ShowNoProfileMessage : EventState

    data class ShowMessage(val message: String) : EventState
  }

  interface Dependencies {
    val coreRunning: StateFlow<Boolean>

    val trafficBlocked: StateFlow<Boolean>

    val profileLoaded: StateFlow<Boolean>

    val events: Flow<RuntimeChange>

    suspend fun queryActiveProfileName(): String?

    suspend fun hasImportedActiveProfile(): Boolean

    suspend fun queryModeText(): String

    suspend fun queryConfiguration(): ProfileWarnings

    suspend fun queryHasProviders(): Boolean

    suspend fun queryTrafficTotal(): String

    fun stopProxyService()
  }
}
