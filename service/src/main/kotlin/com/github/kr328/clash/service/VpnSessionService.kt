package com.github.kr328.clash.service

import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import com.github.kr328.clash.common.util.intent
import com.github.kr328.clash.service.runtime.runRuntime
import kotlinx.coroutines.CompletableDeferred

// Android can unbind a dying VpnService without scheduling its sticky restart.
// Keep the started foreground service separate from the system VPN binding.
class VpnSessionService : ProxyService() {
  override suspend fun runCore(revoke: () -> Unit): String? {
    val connected = CompletableDeferred<TunService>()
    val connection =
      object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
          connected.complete((binder as TunService.LocalBinder).service)
        }

        override fun onServiceDisconnected(name: ComponentName) = revoke()

        override fun onBindingDied(name: ComponentName) = revoke()

        override fun onNullBinding(name: ComponentName) = revoke()
      }
    check(bindService(TunService::class.intent, connection, BIND_AUTO_CREATE)) {
      "Cannot bind VPN service"
    }
    try {
      val vpn = connected.await()
      vpn.revoked = revoke
      try {
        // Never prepare or reclaim another VPN on a sticky restart. Android
        // checks that we still own the grant when the builder establishes.
        return runRuntime(this, vpn.createTun())
      } finally {
        vpn.revoked = null
      }
    } finally {
      unbindService(connection)
    }
  }
}
