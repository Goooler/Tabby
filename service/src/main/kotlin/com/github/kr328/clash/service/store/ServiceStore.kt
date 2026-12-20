package com.github.kr328.clash.service.store

import android.content.Context
import com.github.kr328.clash.common.store.Store
import com.github.kr328.clash.common.store.asStoreProvider
import com.github.kr328.clash.core.ProxyCore.CongestionController
import com.github.kr328.clash.core.model.AccessControlMode
import com.github.kr328.clash.service.PreferenceProvider
import kotlin.uuid.Uuid

class ServiceStore(context: Context) {
  private val store =
    Store(PreferenceProvider.createSharedPreferencesFromContext(context).asStoreProvider())

  var activeProfile: Uuid? by
    store.typedString(
      key = "active_profile",
      from = { if (it.isBlank()) null else Uuid.parse(it) },
      to = { it?.toString().orEmpty() },
    )

  var bypassPrivateNetwork: Boolean by
    store.boolean(key = "bypass_private_network", defaultValue = true)

  var accessControlMode: AccessControlMode by
    store.enum(
      key = "access_control_mode",
      defaultValue = AcceptAll,
      values = AccessControlMode.entries.toTypedArray(),
    )

  var accessControlPackages by
    store.stringSet(key = "access_control_packages", defaultValue = emptySet())

  var dnsHijacking by store.boolean(key = "dns_hijacking", defaultValue = true)

  var systemProxy by store.boolean(key = "system_proxy", defaultValue = true)

  var allowBypass by store.boolean(key = "allow_bypass", defaultValue = true)

  var allowIpv6 by store.boolean(key = "allow_ipv6", defaultValue = false)

  var congestionController by
    store.enum(
      "tun_congestion_controller",
      CongestionController.CUBIC,
      CongestionController.entries.toTypedArray(),
    )

  var dynamicNotification by store.boolean(key = "dynamic_notification", defaultValue = true)
}
