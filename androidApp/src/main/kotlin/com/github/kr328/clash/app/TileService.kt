package com.github.kr328.clash.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import com.github.kr328.clash.common.R as CommonR
import com.github.kr328.clash.common.compat.registerReceiverCompat
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.di.AppInfoProvider
import com.github.kr328.clash.glue.remote.StatusClient
import com.github.kr328.clash.glue.util.startProxyService
import com.github.kr328.clash.glue.util.stopProxyService
import com.github.kr328.clash.service.R as ServiceR
import org.koin.android.ext.android.inject

class TileService : android.service.quicksettings.TileService() {
  private val appInfoProvider: AppInfoProvider by inject()

  private var currentProfile = ""
  private var coreRunning = false

  override fun onClick() {
    val tile = qsTile ?: return

    when (tile.state) {
      Tile.STATE_INACTIVE -> {
        startProxyService()
      }
      Tile.STATE_ACTIVE -> {
        stopProxyService()
      }
    }
  }

  override fun onStartListening() {
    super.onStartListening()

    registerReceiverCompat(
      receiver,
      IntentFilter().apply {
        addAction(Intents.ACTION_CORE_STARTED)
        addAction(Intents.ACTION_CORE_STOPPED)
        addAction(Intents.ACTION_PROFILE_BLOCKED)
        addAction(Intents.ACTION_PROFILE_LOADED)
        addAction(Intents.ACTION_SERVICE_RECREATED)
      },
      appInfoProvider.receiveBroadcastsPermission,
      null,
    )

    refresh()
  }

  private fun refresh() {
    val status = StatusClient(this).status()
    coreRunning = status != null
    currentProfile =
      if (status?.blocked == true) getString(ServiceR.string.vpn_traffic_blocked)
      else status?.name.orEmpty()
    updateTile()
  }

  override fun onStopListening() {
    super.onStopListening()

    unregisterReceiver(receiver)
  }

  private fun updateTile() {
    val tile = qsTile ?: return

    tile.state = if (coreRunning) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE

    tile.label = currentProfile.ifEmpty { getText(CommonR.string.tabby) }

    tile.icon = Icon.createWithResource(this, CommonR.drawable.ic_tabby_small)

    tile.updateTile()
  }

  private val receiver =
    object : BroadcastReceiver() {
      override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
          Intents.ACTION_CORE_STARTED -> {
            coreRunning = true

            currentProfile = ""
          }
          Intents.ACTION_CORE_STOPPED,
          Intents.ACTION_SERVICE_RECREATED -> {
            coreRunning = false

            currentProfile = ""
          }
          Intents.ACTION_PROFILE_BLOCKED,
          Intents.ACTION_PROFILE_LOADED -> return refresh()
        }

        updateTile()
      }
    }
}
