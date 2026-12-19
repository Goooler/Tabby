package com.github.kr328.clash.service

import android.content.Intent
import android.os.Binder
import android.os.IBinder
import co.touchlab.kermit.Logger
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.service.clash.launchRuntime
import com.github.kr328.clash.service.clash.module.StaticNotificationModule
import com.github.kr328.clash.service.util.ClashServiceController
import com.github.kr328.clash.service.util.cancelAndJoinBlocking

class ClashService : BaseService() {
  private var reason: String? = null
  private val controller = ClashServiceController(this) { startRuntime() }

  private fun startRuntime() {
    launchRuntime(this) {
      reason = it
      controller.onFinished(it)
    }
  }

  override fun onCreate() {
    super.onCreate()

    StaticNotificationModule.createNotificationChannel(this)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    controller.onStart(startId)

    return START_STICKY
  }

  override fun onBind(intent: Intent?): IBinder {
    return Binder()
  }

  override fun onDestroy() {
    controller.onDestroy(reason)

    cancelAndJoinBlocking()

    Logger.i("ClashService destroyed: ${reason ?: "successfully"}")

    super.onDestroy()
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)

    Clash.forceGc()
  }
}
