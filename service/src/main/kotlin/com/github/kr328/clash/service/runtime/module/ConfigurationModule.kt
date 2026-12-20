package com.github.kr328.clash.service.runtime.module

import android.app.Service
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.getSystemService
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.util.getSerializableCompat
import com.github.kr328.clash.core.ProxyCore
import com.github.kr328.clash.core.database.ImportedDao
import com.github.kr328.clash.core.database.SelectionDao
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.service.TunService
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.service.util.sendBroadcastSelf
import com.github.kr328.clash.service.util.sendProfileLoaded
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext

class ConfigurationModule(service: Service, private val vpn: Boolean) :
  Module<ConfigurationModule.LoadException>(service) {
  data class LoadException(val message: String)

  private val store = ServiceStore(service)

  override suspend fun run() = coroutineScope { watchProfiles() }

  // establish() can return before Android has switched the default route to the VPN.
  private suspend fun awaitVpn(): Boolean {
    val connectivity = service.getSystemService<ConnectivityManager>()!!
    val ready = CompletableDeferred<Unit>()
    val callback =
      object : ConnectivityManager.NetworkCallback() {
        private var vpn: Network? = null

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
          vpn = network.takeIf { capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
        }

        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
          if (
            network == vpn &&
              properties.linkAddresses.any { it.address.hostAddress == TunService.TUN_GATEWAY }
          ) {
            ready.complete(Unit)
          }
        }
      }
    try {
      connectivity.registerDefaultNetworkCallback(callback)
    } catch (e: RuntimeException) {
      Logger.w("Cannot confirm VPN routing", e)
      return false
    }
    try {
      ready.await()
      return true
    } finally {
      try {
        connectivity.unregisterNetworkCallback(callback)
      } catch (e: RuntimeException) {
        Logger.w("Cannot unregister VPN callback", e)
      }
    }
  }

  private suspend fun CoroutineScope.watchProfiles() {
    val broadcasts = receiveBroadcast {
      addAction(Intents.ACTION_PROFILE_CHANGED)
      addAction(Intents.ACTION_OVERRIDE_CHANGED)
    }

    var loaded: Uuid? = null
    var pendingBlock: Job? = null

    suspend fun blockTraffic() {
      pendingBlock?.cancelAndJoin()
      pendingBlock =
        launch(Dispatchers.Main.immediate) {
          if (!awaitVpn()) return@launch
          StatusProvider.profile.value = StatusProvider.Profile(blocked = true)
          service.sendBroadcastSelf(Intent(Intents.ACTION_PROFILE_BLOCKED))
        }
    }

    var initial = true
    while (true) {
      var changed: Uuid? = null
      if (!initial) {
        val intent =
          select<Intent?> {
            ProxyCore.onTunFault { null }
            broadcasts.onReceive { it }
          }
        if (intent == null) {
          if (!ProxyCore.isForwarding) {
            loaded = null
            blockTraffic()
          }
          continue
        }
        if (intent.action == Intents.ACTION_PROFILE_CHANGED)
          changed = intent.getSerializableCompat(Intents.EXTRA_UUID)
      }
      initial = false

      try {
        val current = store.activeProfile ?: throw NullPointerException("No profile selected")

        if (current == loaded && changed != null && changed != loaded) continue
        val active =
          ImportedDao().queryByUUID(current) ?: throw NullPointerException("No profile selected")

        val selections =
          SelectionDao().querySelections(active.uuid).associate { it.proxy to it.selected }
        require(active.ageSecretKey.isNullOrBlank()) { "Encrypted profiles are unsupported" }
        pendingBlock?.cancelAndJoin()
        ProxyCore.load(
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
        if (vpn && !ProxyCore.isForwarding) {
          loaded = null
          blockTraffic()
        } else if (loaded == null || !ImportedDao().exists(loaded)) {
          return enqueueEvent(LoadException(e.message ?: "Unknown"))
        } else if (!ProxyCore.isForwarding) {
          withContext(Dispatchers.Main.immediate) {
            StatusProvider.profile.value = StatusProvider.Profile()
          }
        }
      }
    }
  }
}
