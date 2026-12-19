package com.github.kr328.clash.service.clash.module

import android.app.Service
import android.content.Intent
import android.net.VpnService
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.util.getSerializableCompat
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.service.data.ImportedDao
import com.github.kr328.clash.service.data.SelectionDao
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.service.util.sendBroadcastSelf
import com.github.kr328.clash.service.util.sendProfileLoaded
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext

class ConfigurationModule(service: Service) : Module<ConfigurationModule.LoadException>(service) {
  data class LoadException(val message: String)

  private val store = ServiceStore(service)
  private val reload = Channel<Unit>(Channel.CONFLATED)

  override suspend fun run() {
    val broadcasts = receiveBroadcast {
      addAction(Intents.ACTION_PROFILE_CHANGED)
      addAction(Intents.ACTION_OVERRIDE_CHANGED)
    }

    var loaded: Uuid? = null

    reload.trySend(Unit)

    while (true) {
      val changed: Uuid? = select {
        broadcasts.onReceive {
          if (it.action == Intents.ACTION_PROFILE_CHANGED)
            it.getSerializableCompat(Intents.EXTRA_UUID)
          else null
        }
        reload.onReceive { null }
      }

      try {
        val current = store.activeProfile ?: throw NullPointerException("No profile selected")

        if (current == loaded && changed != null && changed != loaded) continue

        val active =
          ImportedDao().queryByUUID(current) ?: throw NullPointerException("No profile selected")

        val selections =
          SelectionDao().querySelections(active.uuid).associate { it.proxy to it.selected }
        require(active.ageSecretKey.isNullOrBlank()) { "Encrypted profiles are unsupported" }
        Clash.load(
          service.importedDir.resolve(active.uuid.toString()),
          selections,
        )
        loaded = current
        withContext(Dispatchers.Main.immediate) {
          StatusProvider.profile.value = StatusProvider.Profile(active.name)
          service.sendProfileLoaded(current)
        }

        Logger.d("Profile ${active.name} loaded")
      } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        Logger.e("Load profile failed: ${e.message}", e)
        // Keep the VPN owner and reload receivers alive even before the first valid
        // profile. Validation errors during forwarding leave the last routes intact.
        if (service is VpnService && !Clash.isForwarding) {
          loaded = null
          withContext(Dispatchers.Main.immediate) {
            StatusProvider.profile.value = StatusProvider.Profile(blocked = true)
            service.sendBroadcastSelf(Intent(Intents.ACTION_PROFILE_BLOCKED))
          }
        } else if (loaded == null || !ImportedDao().exists(loaded)) {
          return enqueueEvent(LoadException(e.message ?: "Unknown"))
        } else if (!Clash.isForwarding) {
          withContext(Dispatchers.Main.immediate) {
            StatusProvider.profile.value = StatusProvider.Profile()
          }
        }
      }
    }
  }
}
