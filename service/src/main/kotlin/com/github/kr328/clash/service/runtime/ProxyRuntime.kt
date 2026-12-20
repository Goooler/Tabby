package com.github.kr328.clash.service.runtime

import android.app.Service
import android.os.Build
import com.github.kr328.clash.core.ProxyCore
import com.github.kr328.clash.service.runtime.module.ConfigurationModule
import com.github.kr328.clash.service.runtime.module.DynamicNotificationModule
import com.github.kr328.clash.service.runtime.module.NetworkObserveModule
import com.github.kr328.clash.service.runtime.module.StaticNotificationModule
import com.github.kr328.clash.service.store.ServiceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select

internal suspend fun runRuntime(service: Service, tun: ProxyCore.Tun?): String? {
  var reason: String? = null
  ProxyCore.withRuntime(tun) {
    coroutineScope {
      val config = ConfigurationModule(service, tun != null)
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
            if (tun != null && Build.VERSION.SDK_INT == 28) {
              tun.service.setUnderlyingNetworks(network?.let { arrayOf(it) })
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
