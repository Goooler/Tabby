package com.github.kr328.clash.home.vm

import android.app.Application
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.direct_mode
import com.github.kr328.clash.common.global_mode
import com.github.kr328.clash.common.rule_mode
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.util.trafficTotal
import com.github.kr328.clash.glue.remote.Broadcasts
import com.github.kr328.clash.glue.remote.Remote
import com.github.kr328.clash.glue.util.stopProxyService
import com.github.kr328.clash.glue.util.withCore
import com.github.kr328.clash.glue.util.withProfile
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.mapNotNull
import org.jetbrains.compose.resources.getString

internal class AndroidDependencies(private val application: Application) :
  HomeViewModel.Dependencies {
  override val coreRunning: StateFlow<Boolean> = Remote.broadcasts.coreRunningFlow
  override val trafficBlocked = Remote.broadcasts.trafficBlockedFlow
  override val profileLoaded: StateFlow<Boolean> = Remote.broadcasts.profileLoadedFlow
  override val events =
    Remote.broadcasts.event.mapNotNull { event ->
      when (event) {
        is Broadcasts.Event.Stopped -> RuntimeChange(event.cause)
        Broadcasts.Event.Started,
        Broadcasts.Event.ProfileLoaded,
        Broadcasts.Event.ProfileChanged,
        Broadcasts.Event.ServiceRecreated -> RuntimeChange()
        is Broadcasts.Event.ProfileUpdateCompleted,
        is Broadcasts.Event.ProfileUpdateFailed -> null
      }
    }

  override suspend fun queryActiveProfileName(): String? = withProfile { queryActive()?.name }

  override suspend fun hasImportedActiveProfile(): Boolean = withProfile {
    queryActive()?.imported == true
  }

  override suspend fun queryModeText() = modeText(withCore { queryTunnelState().mode })

  override suspend fun queryConfiguration() = withCore {
    queryConfiguration()
  }
    .let { config ->
      ProfileWarnings(
        config.warnings.map {
          Warning(it.quarantined, it.subject?.name, it.path, it.message, it.code)
        },
        config.ignoredSettings,
      )
    }

  override suspend fun queryHasProviders(): Boolean = withCore { queryProviders().isNotEmpty() }

  override suspend fun queryTrafficTotal(): String = withCore {
    queryTrafficTotal()
  }
    .trafficTotal()

  private suspend fun modeText(mode: TunnelState.Mode): String {
    return when (mode) {
      Direct -> getString(CommonRes.string.direct_mode)
      Global -> getString(CommonRes.string.global_mode)
      Rule -> getString(CommonRes.string.rule_mode)
    }
  }

  override fun stopProxyService() {
    application.stopProxyService()
  }
}
