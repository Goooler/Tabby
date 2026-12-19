package com.github.kr328.clash.service

import android.content.Context
import co.touchlab.kermit.Logger
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.database.Selection
import com.github.kr328.clash.core.database.SelectionDao
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.ProviderList
import com.github.kr328.clash.core.model.ProxyGroup
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.Traffic
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.model.UiConfiguration
import com.github.kr328.clash.service.remote.IClashManager
import com.github.kr328.clash.service.remote.ILogObserver
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.sendOverrideChanged
import com.github.kr328.clash.service.util.sendProfileLoaded
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class ClashManager(private val context: Context) :
  IClashManager, CoroutineScope by CoroutineScope(Dispatchers.IO) {
  private val store = ServiceStore(context)
  private var logReceiver: Job? = null

  override fun queryTunnelState(): TunnelState {
    return Clash.queryTunnelState()
  }

  override fun queryTrafficTotal(): Traffic {
    return Clash.queryTrafficTotal()
  }

  override fun queryProxyGroupNames(excludeNotSelectable: Boolean): List<String> {
    return Clash.queryGroupNames(excludeNotSelectable)
  }

  override fun queryProxyGroup(name: String, proxySort: ProxySort): ProxyGroup {
    return Clash.queryGroup(name, proxySort)
  }

  override fun queryConfiguration(): UiConfiguration {
    return Clash.queryConfiguration()
  }

  override fun queryProviders(): ProviderList {
    return ProviderList(Clash.queryProviders())
  }

  override fun queryOverride(slot: Clash.OverrideSlot): ConfigurationOverride {
    return Clash.queryOverride(slot)
  }

  @Synchronized
  override fun patchSelector(group: String, name: String): Boolean {
    val current = store.activeProfile ?: return false
    if (!Clash.patchSelector(current.toString(), group, name)) return false
    runBlocking {
      SelectionDao().setSelected(Selection(current, group, name))
    }
    return true
  }

  override fun patchOverride(slot: Clash.OverrideSlot, configuration: ConfigurationOverride) {
    if (Clash.patchOverride(slot, configuration)) context.sendOverrideChanged()
    else store.activeProfile?.let { context.sendProfileLoaded(it) }
  }

  override fun clearOverride(slot: Clash.OverrideSlot) {
    Clash.clearOverride(slot)
    context.sendOverrideChanged()
  }

  override suspend fun healthCheck(group: String) {
    return Clash.healthCheck(group)
  }

  override suspend fun healthCheckProxy(group: String, name: String) {
    return Clash.healthCheckProxy(group, name)
  }

  override suspend fun updateProvider(type: Provider.Type, name: String) {
    return Clash.updateProvider(type, name)
  }

  override fun setLogObserver(observer: ILogObserver?) {
    synchronized(this) {
      logReceiver?.cancel()
      logReceiver = observer?.let {
        launch {
          try {
            Clash.subscribeLogcat().collect { item -> it.newItem(item) }
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Logger.w("Log observer stopped", e)
          }
        }
      }
    }
  }
}
