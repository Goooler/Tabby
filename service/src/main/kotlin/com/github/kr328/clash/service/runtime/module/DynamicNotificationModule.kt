package com.github.kr328.clash.service.runtime.module

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.getSystemService
import com.github.kr328.clash.common.compat.registerReceiverCompat
import com.github.kr328.clash.core.ProxyCore
import com.github.kr328.clash.core.model.TrafficSnapshot
import com.github.kr328.clash.core.util.trafficDownload
import com.github.kr328.clash.core.util.trafficUpload
import com.github.kr328.clash.service.R
import com.github.kr328.clash.service.StatusProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalCoroutinesApi::class)
internal fun notificationUpdates(
  profiles: StateFlow<StatusProvider.Profile>,
  interactive: Flow<Boolean>,
  traffic: StateFlow<TrafficSnapshot>,
  notificationsEnabled: Flow<Boolean>,
) =
  combine(profiles, interactive.distinctUntilChanged()) { profile, awake -> profile to awake }
    .flatMapLatest { (profile, awake) ->
      // Still publish profile transitions while asleep. Wake replays the latest sample.
      when {
        profile.blocked || profile.name == null -> flowOf(profile to null)
        !awake -> flowOf(profile to traffic.value)
        else -> traffic.map { profile to it }
      }
    }
    .distinctUntilChanged()
    .whileNotificationsEnabled(notificationsEnabled)

class DynamicNotificationModule(service: Service) : NotificationModule(service) {
  private fun update(state: StatusProvider.Profile, sample: TrafficSnapshot?) {
    if (state.blocked) {
      builder.showBlocked(service)
      notifyStatus()
      return
    }
    val name = state.name ?: return
    builder.setContentTitle(name)
    val (now, total) = checkNotNull(sample)

    val uploading = now.trafficUpload()
    val downloading = now.trafficDownload()
    val uploaded = total.trafficUpload()
    val downloaded = total.trafficDownload()

    builder
      .setContentText(
        service.getString(R.string.tabby_notification_content, "$uploading/s", "$downloading/s"),
      )
      .setSubText(service.getString(R.string.tabby_notification_content, uploaded, downloaded))
    notifyStatus()
  }

  private fun notifyStatus() {
    @Suppress("MissingPermission") // Only collected while app notifications are enabled.
    notificationManager.notify(R.id.nf_tabby_status, builder.build())
  }

  override suspend fun run() {
    val power = service.getSystemService<PowerManager>()
    val interactive = callbackFlow {
      val receiver =
        object : BroadcastReceiver() {
          override fun onReceive(context: Context, intent: Intent) {
            trySend(Unit)
          }
        }
      val filter =
        IntentFilter().apply {
          addAction(Intent.ACTION_SCREEN_ON)
          addAction(Intent.ACTION_SCREEN_OFF)
        }
      service.registerReceiverCompat(receiver, filter)
      trySend(Unit)
      awaitClose { service.unregisterReceiver(receiver) }
    }
      .conflate()
      .map { power?.isInteractive ?: true }

    notificationUpdates(
        StatusProvider.profile,
        interactive,
        ProxyCore.traffic,
        notificationsEnabled(),
      )
      .collect { (state, sample) ->
        update(state, sample)
      }
  }
}
