package com.github.kr328.clash.settings.vm

import com.github.kr328.clash.core.model.AccessControlMode

internal enum class CongestionController {
  CUBIC,
  Reno,
  BBR,
}

internal data class NetworkSettingsState(
  val hasSystemProxyOption: Boolean,
  val enableVpn: Boolean,
  val bypassPrivateNetwork: Boolean,
  val dnsHijacking: Boolean,
  val allowBypass: Boolean,
  val allowIpv6: Boolean,
  val systemProxy: Boolean,
  val congestionController: CongestionController,
  val accessControlMode: AccessControlMode,
)
