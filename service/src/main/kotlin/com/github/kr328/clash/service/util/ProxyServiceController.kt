package com.github.kr328.clash.service.util

import android.app.Service
import android.app.Service.STOP_FOREGROUND_REMOVE
import android.content.Intent
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.service.ProxyService
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.service.runtime.module.StaticNotificationModule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.withContext

internal class ProxyServiceController(
  private val service: ProxyService,
) : ServiceRuns.Owner {
  fun onStart(intent: Intent?, startId: Int): Int {
    if (intent == null) {
      return if (runs.restore(this, startId, StatusProvider.shouldStartCoreOnBoot))
        Service.START_STICKY
      else Service.START_NOT_STICKY
    }
    if (intent.action == Intents.ACTION_CORE_REQUEST_STOP) {
      runs.stop(this, startId)
      return Service.START_NOT_STICKY
    }
    runs.start(this, startId)
    return Service.START_STICKY
  }

  fun onDestroy() = runs.destroy(this)

  override fun started() {
    StatusProvider.profile.value = StatusProvider.Profile()
    StatusProvider.serviceRunning = true
    StaticNotificationModule.notifyLoadingNotification(service)
    service.sendCoreStarted()
  }

  override suspend fun run(revoke: () -> Unit): String? =
    try {
      withContext(Dispatchers.IO) { service.runCore(revoke) }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Logger.e("Concord service failed", e)
      e.message
    }

  override fun stopping() {
    StatusProvider.shouldStartCoreOnBoot = false
  }

  override fun stopped(reason: String?) {
    StatusProvider.profile.value = StatusProvider.Profile()
    StatusProvider.serviceRunning = false
    service.sendCoreStopped(reason)
  }

  override fun release(startId: Int) {
    service.stopForeground(STOP_FOREGROUND_REMOVE)
    service.stopSelf(startId)
  }

  private companion object {
    val runs = ServiceRuns(MainScope())
  }
}
