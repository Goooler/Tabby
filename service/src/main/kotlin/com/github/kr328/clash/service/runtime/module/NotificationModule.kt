package com.github.kr328.clash.service.runtime.module

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import com.github.kr328.clash.common.R as CommonR
import com.github.kr328.clash.common.compat.getColorCompat
import com.github.kr328.clash.common.compat.pendingIntentFlags
import com.github.kr328.clash.common.util.mainIntent
import com.github.kr328.clash.service.R
import kotlin.LazyThreadSafetyMode.NONE
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow

@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> Flow<T>.whileNotificationsEnabled(enabled: Flow<Boolean>): Flow<T> =
  enabled.distinctUntilChanged().flatMapLatest { if (it) this else emptyFlow() }

sealed class NotificationModule(service: Service) : Module<Unit>(service) {
  protected val builder by
    lazy(NONE) {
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
    }

  protected val notificationManager = NotificationManagerCompat.from(service)

  protected fun notificationsEnabled(): Flow<Boolean> =
    notificationPermissionChanges().map { notificationManager.areNotificationsEnabled() }

  private fun notificationPermissionChanges(): Flow<Unit> {
    val broadcasts =
      receiveBroadcast(false, Channel.CONFLATED) {
          addAction(NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED)
        }
        .receiveAsFlow()
        .map { Unit }

    // Runtime grants can bypass ACTION_APP_BLOCK_STATE_CHANGED.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val op = AppOpsManager.permissionToOp(Manifest.permission.POST_NOTIFICATIONS)
      val appOps = service.getSystemService<AppOpsManager>()
      if (op != null && appOps != null) {
        val appOpChanges = callbackFlow {
          val listener = AppOpsManager.OnOpChangedListener { _, _ -> trySend(Unit) }
          appOps.startWatchingMode(op, service.packageName, listener)
          trySend(Unit)
          awaitClose { appOps.stopWatchingMode(listener) }
        }
          .conflate()
        return merge(broadcasts, appOpChanges).conflate()
      }
    }
    return broadcasts.onStart { emit(Unit) }
  }
}
