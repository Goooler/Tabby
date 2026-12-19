package com.github.kr328.clash.service.clash

import android.app.Service
import android.net.VpnService
import android.os.Build
import co.touchlab.kermit.Logger
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.service.clash.module.CloseModule
import com.github.kr328.clash.service.clash.module.ConfigurationModule
import com.github.kr328.clash.service.clash.module.DynamicNotificationModule
import com.github.kr328.clash.service.clash.module.NetworkObserveModule
import com.github.kr328.clash.service.clash.module.StaticNotificationModule
import com.github.kr328.clash.service.store.ServiceStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val globalLock = Mutex()

fun CoroutineScope.launchRuntime(
  service: Service,
  tun: () -> Clash.Tun? = { null },
  finished: (String?) -> Unit,
) {
  launch(Dispatchers.IO) {
    globalLock.withLock {
      var reason: String? = null
      try {
        Clash.withRuntime(tun()) {
          coroutineScope {
            val close = CloseModule(service)
            val config = ConfigurationModule(service)
            val network = NetworkObserveModule(service)
            val notification =
              if (ServiceStore(service).dynamicNotification) DynamicNotificationModule(service)
              else StaticNotificationModule(service)
            for (module in listOf(close, notification, network, config)) launch { module.execute() }
            while (isActive) {
              val quit = select {
                close.onEvent { true }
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
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        reason = e.message
        Logger.e("Concord service failed", e)
      } finally {
        finished(reason)
      }
    }
  }
}
