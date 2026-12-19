package com.github.kr328.clash.glue.util

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.util.intent
import com.github.kr328.clash.glue.store.UiStore
import com.github.kr328.clash.service.ClashService
import com.github.kr328.clash.service.VpnSessionService

fun Context.startClashService(): Intent? {
  val startTun = UiStore().enableVpn

  if (startTun) {
    val vpnRequest = VpnService.prepare(this)
    if (vpnRequest != null) return vpnRequest

    startForegroundService(VpnSessionService::class.intent)
  } else {
    startForegroundService(ClashService::class.intent)
  }

  return null
}

fun Context.stopClashService() {
  // Deliver stop through the same Android command queue, even during core initialization.
  val service =
    if (UiStore().enableVpn) VpnSessionService::class.intent else ClashService::class.intent
  startService(service.setAction(Intents.ACTION_CLASH_REQUEST_STOP))
}
