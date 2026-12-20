package com.github.kr328.clash.service

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import com.github.kr328.clash.core.ProxyCore
import com.github.kr328.clash.service.runtime.module.StaticNotificationModule
import com.github.kr328.clash.service.runtime.runRuntime
import com.github.kr328.clash.service.util.ProxyServiceController

open class ProxyService : Service() {
  private val controller = ProxyServiceController(this)

  internal open suspend fun runCore(revoke: () -> Unit): String? = runRuntime(this, null)

  override fun onCreate() {
    super.onCreate()

    StaticNotificationModule.createNotificationChannel(this)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) =
    controller.onStart(intent, startId)

  override fun onBind(intent: Intent?): IBinder {
    return Binder()
  }

  override fun onDestroy() {
    controller.onDestroy()
    super.onDestroy()
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    ProxyCore.onTrimMemory(level)
  }

  @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
  override fun onLowMemory() {
    super.onLowMemory()
    ProxyCore.onLowMemory()
  }
}
