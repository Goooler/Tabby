package com.github.kr328.clash.glue.util

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.util.intent
import com.github.kr328.clash.glue.store.UiStore
import com.github.kr328.clash.service.ProxyService
import com.github.kr328.clash.service.VpnSessionService

fun Context.startProxyService(): Intent? {
  val startTun = UiStore().enableVpn

  if (startTun) {
    val vpnRequest = VpnService.prepare(this)
    if (vpnRequest != null) return vpnRequest

    startForegroundService(VpnSessionService::class.intent)
  } else {
    startForegroundService(ProxyService::class.intent)
  }

  return null
}

fun Context.stopProxyService() {
  // Deliver stop through the same Android command queue, even during core initialization.
  val service =
    if (UiStore().enableVpn) VpnSessionService::class.intent else ProxyService::class.intent
  startService(service.setAction(Intents.ACTION_CORE_REQUEST_STOP))
}
