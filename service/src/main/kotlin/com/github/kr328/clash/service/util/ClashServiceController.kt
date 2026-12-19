package com.github.kr328.clash.service.util

import android.app.Service
import android.app.Service.STOP_FOREGROUND_REMOVE
import android.content.Intent
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.service.clash.module.StaticNotificationModule
import com.github.kr328.clash.service.clash.runRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.withContext

internal class ClashServiceController(
  private val service: Service,
  private val tun: () -> Clash.Tun? = { null },
) : ServiceRuns.Owner {
  fun onStart(intent: Intent?, startId: Int): Int {
    if (intent?.action == Intents.ACTION_CLASH_REQUEST_STOP) {
      runs.stop(this, startId)
      return Service.START_NOT_STICKY
    }
    runs.start(this, startId)
    return Service.START_STICKY
  }

  fun onDestroy() = runs.destroy(this)

  fun onRevoke() = runs.revoke(this)

  override fun started() {
    StatusProvider.profile.value = StatusProvider.Profile()
    StatusProvider.serviceRunning = true
    StaticNotificationModule.notifyLoadingNotification(service)
    service.sendClashStarted()
  }

  override suspend fun run(): String? =
    try {
      withContext(Dispatchers.IO) { runRuntime(service, tun()) }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Logger.e("Concord service failed", e)
      e.message
    }

  override fun stopped(reason: String?) {
    StatusProvider.profile.value = StatusProvider.Profile()
    StatusProvider.serviceRunning = false
    service.sendClashStopped(reason)
  }

  override fun release(startId: Int) {
    service.stopForeground(STOP_FOREGROUND_REMOVE)
    service.stopSelf(startId)
  }

  private companion object {
    val runs = ServiceRuns(MainScope())
  }
}
