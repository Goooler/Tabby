package com.github.kr328.clash.service.runtime.module

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import com.github.kr328.clash.common.R as CommonR
import com.github.kr328.clash.common.compat.getColorCompat
import com.github.kr328.clash.common.compat.pendingIntentFlags
import com.github.kr328.clash.common.util.mainIntent
import com.github.kr328.clash.core.ProxyCore
import com.github.kr328.clash.core.model.TrafficSnapshot
import com.github.kr328.clash.core.util.trafficDownload
import com.github.kr328.clash.core.util.trafficUpload
import com.github.kr328.clash.service.R
import com.github.kr328.clash.service.StatusProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow

@OptIn(ExperimentalCoroutinesApi::class)
internal fun notificationUpdates(
  profiles: StateFlow<StatusProvider.Profile>,
  interactive: Flow<Boolean>,
  traffic: StateFlow<TrafficSnapshot>,
  notificationsEnabled: Flow<Boolean>,
) =
  notificationsEnabled.distinctUntilChanged().flatMapLatest { enabled ->
    if (!enabled) return@flatMapLatest emptyFlow()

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
  }

class DynamicNotificationModule(service: Service) : Module<Unit>(service) {
  private val builder =
    NotificationCompat.Builder(service, StaticNotificationModule.CHANNEL_ID)
      .setSmallIcon(CommonR.drawable.ic_tabby_small)
      .setOngoing(true)
      .setColor(service.getColorCompat(CommonR.color.color_tabby_light))
      .setOnlyAlertOnce(true)
      .setShowWhen(false)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .setContentIntent(
        PendingIntent.getActivity(
          service,
          R.id.nf_tabby_status,
          mainIntent {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          },
          pendingIntentFlags(PendingIntent.FLAG_UPDATE_CURRENT),
        ),
      )

  private val notificationManager = NotificationManagerCompat.from(service)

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

  private fun notificationPermissionChanges(): Flow<Unit> {
    // Runtime grants can bypass ACTION_APP_BLOCK_STATE_CHANGED.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val op = AppOpsManager.permissionToOp(Manifest.permission.POST_NOTIFICATIONS)
      val appOps = service.getSystemService<AppOpsManager>()
      if (op != null && appOps != null) {
        return callbackFlow {
          val listener = AppOpsManager.OnOpChangedListener { _, _ -> trySend(Unit) }
          appOps.startWatchingMode(op, service.packageName, listener)
          trySend(Unit)
          awaitClose { appOps.stopWatchingMode(listener) }
        }
      }
    }
    return receiveBroadcast(false, Channel.CONFLATED) {
        addAction(NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED)
      }
      .receiveAsFlow()
      .map { Unit }
      .onStart { emit(Unit) }
  }

  override suspend fun run() {
    val notificationsEnabled =
      notificationPermissionChanges().map { notificationManager.areNotificationsEnabled() }
    val interactive =
      receiveBroadcast(false, Channel.CONFLATED) {
          addAction(Intent.ACTION_SCREEN_ON)
          addAction(Intent.ACTION_SCREEN_OFF)
        }
        .receiveAsFlow()
        .map { it.action == Intent.ACTION_SCREEN_ON }
        .onStart { emit(service.getSystemService<PowerManager>()?.isInteractive ?: true) }

    notificationUpdates(
        StatusProvider.profile,
        interactive,
        ProxyCore.traffic,
        notificationsEnabled,
      )
      .collect { (state, sample) ->
        update(state, sample)
      }
  }
}
