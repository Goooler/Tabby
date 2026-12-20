package com.github.kr328.clash.home.vm

import android.app.Application
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.direct_mode
import com.github.kr328.clash.common.global_mode
import com.github.kr328.clash.common.rule_mode
import com.github.kr328.clash.common.unable_to_start_vpn
import com.github.kr328.clash.core.model.Traffic
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.model.UiConfiguration
import com.github.kr328.clash.core.util.trafficTotal
import com.github.kr328.clash.glue.remote.Broadcasts
import com.github.kr328.clash.glue.remote.Remote
import com.github.kr328.clash.glue.util.startProxyService
import com.github.kr328.clash.glue.util.stopProxyService
import com.github.kr328.clash.glue.util.withCore
import com.github.kr328.clash.glue.util.withProfile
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
      dependencies.events.collect { broadcastEvent ->
        when (broadcastEvent) {
          ServiceRecreated,
          Started,
          ProfileChanged -> fetch()
          ProfileLoaded -> fetch()
          is Stopped -> {
            broadcastEvent.cause?.let { message ->
              eventState.tryEmit(EventState.ShowMessage(message))
            }
            fetch()
          }
          is ProfileUpdateCompleted,
          is ProfileUpdateFailed -> Unit
        }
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

  fun onVpnPermissionGranted() {
    dependencies.startProxyService()
  }

  fun onVpnPermissionDenied() {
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
            configuration = UiConfiguration(),
            profileName = profileName,
          )
        }
        return@launch
      }

      val mode = dependencies.modeText(dependencies.queryMode())
      val hasProviders = dependencies.queryHasProviders()
      val configuration = dependencies.queryConfiguration()

      if (!coreRunning.value || !dependencies.profileLoaded.value) {
        uiState.update {
          it.copy(
            mode = null,
            hasProviders = false,
            configuration = UiConfiguration(),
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
        configuration = UiConfiguration(),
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
          uiState.update { it.copy(forwarded = total.trafficTotal()) }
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

      try {
        val vpnRequest = dependencies.startProxyService()
        if (vpnRequest != null) {
          eventState.tryEmit(EventState.RequestVpnPermission(vpnRequest))
        }
      } catch (e: Exception) {
        Logger.e("Failed to start the Concord service: ${e.message}", e)
        eventState.tryEmit(EventState.ShowMessage(dependencies.unableToStartVpnText()))
        uiState.update { it.copy(isTransitioning = false) }
        cancelTransitionTimeout()
      }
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
    val configuration: UiConfiguration = UiConfiguration(),
    val isTransitioning: Boolean = false,
  )

  sealed interface EventState {
    data class RequestVpnPermission(val intent: Intent) : EventState

    data object ShowNoProfileMessage : EventState

    data class ShowMessage(val message: String) : EventState
  }

  interface Dependencies {
    val coreRunning: StateFlow<Boolean>

    val trafficBlocked: StateFlow<Boolean>

    val profileLoaded: StateFlow<Boolean>

    val events: Flow<Broadcasts.Event>

    suspend fun queryActiveProfileName(): String?

    suspend fun hasImportedActiveProfile(): Boolean

    suspend fun queryMode(): TunnelState.Mode

    suspend fun queryConfiguration(): UiConfiguration

    suspend fun queryHasProviders(): Boolean

    suspend fun queryTrafficTotal(): Traffic

    suspend fun modeText(mode: TunnelState.Mode): String

    suspend fun unableToStartVpnText(): String

    fun startProxyService(): Intent?

    fun stopProxyService()
  }
}

internal class AndroidDependencies(private val application: Application) :
  HomeViewModel.Dependencies {
  override val coreRunning: StateFlow<Boolean> = Remote.broadcasts.coreRunningFlow
  override val trafficBlocked = Remote.broadcasts.trafficBlockedFlow
  override val profileLoaded: StateFlow<Boolean> = Remote.broadcasts.profileLoadedFlow
  override val events: Flow<Broadcasts.Event> = Remote.broadcasts.event

  override suspend fun queryActiveProfileName(): String? = withProfile { queryActive()?.name }

  override suspend fun hasImportedActiveProfile(): Boolean = withProfile {
    queryActive()?.imported == true
  }

  override suspend fun queryMode(): TunnelState.Mode = withCore { queryTunnelState().mode }

  override suspend fun queryConfiguration() = withCore { queryConfiguration() }

  override suspend fun queryHasProviders(): Boolean = withCore { queryProviders().isNotEmpty() }

  override suspend fun queryTrafficTotal(): Traffic = withCore { queryTrafficTotal() }

  override suspend fun modeText(mode: TunnelState.Mode): String {
    return when (mode) {
      Direct -> getString(CommonRes.string.direct_mode)
      Global -> getString(CommonRes.string.global_mode)
      Rule -> getString(CommonRes.string.rule_mode)
    }
  }

  override suspend fun unableToStartVpnText(): String {
    return getString(CommonRes.string.unable_to_start_vpn)
  }

  override fun startProxyService(): Intent? = application.startProxyService()

  override fun stopProxyService() {
    application.stopProxyService()
  }
}
