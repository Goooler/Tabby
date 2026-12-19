package com.github.kr328.clash.service

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.service.clash.module.StaticNotificationModule
import com.github.kr328.clash.service.clash.runRuntime
import com.github.kr328.clash.service.util.ClashServiceController

open class ClashService : Service() {
  private val controller = ClashServiceController(this)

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
    Clash.onTrimMemory(level)
  }

  @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
  override fun onLowMemory() {
    super.onLowMemory()
    Clash.onLowMemory()
  }
}
