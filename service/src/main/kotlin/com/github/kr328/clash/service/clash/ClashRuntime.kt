package com.github.kr328.clash.service.clash

import android.app.Service
import android.net.VpnService
import android.os.Build
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.service.clash.module.ConfigurationModule
import com.github.kr328.clash.service.clash.module.DynamicNotificationModule
import com.github.kr328.clash.service.clash.module.NetworkObserveModule
import com.github.kr328.clash.service.clash.module.StaticNotificationModule
import com.github.kr328.clash.service.store.ServiceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select

internal suspend fun runRuntime(service: Service, tun: Clash.Tun?): String? {
  var reason: String? = null
  Clash.withRuntime(tun) {
    coroutineScope {
      val config = ConfigurationModule(service)
      val network = NetworkObserveModule(service)
      val notification =
        if (ServiceStore(service).dynamicNotification) DynamicNotificationModule(service)
        else StaticNotificationModule(service)
      launch(Dispatchers.Main.immediate) { notification.execute() }
      launch { network.execute() }
      launch { config.execute() }
      while (isActive) {
        val quit = select {
          config.onEvent {
            reason = it.message
            true
          }
          network.onEvent { network ->
            if (service is VpnService && Build.VERSION.SDK_INT == 28) {
              service.setUnderlyingNetworks(network?.let { arrayOf(it) })
            }
            false
          }
        }
        if (quit) break
      }
      coroutineContext.cancelChildren()
    }
  }
  return reason
}
