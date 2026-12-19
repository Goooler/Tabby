package com.github.kr328.clash.proxy.vm

import com.github.kr328.clash.core.ProxyCore
import com.github.kr328.clash.core.model.Proxy as RemoteProxy
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.RoutingMode
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.glue.remote.Broadcasts
import com.github.kr328.clash.glue.remote.Remote
import com.github.kr328.clash.glue.store.UiStore
import com.github.kr328.clash.glue.util.withCore
import kotlinx.coroutines.flow.mapNotNull

internal class AndroidProxyRepository(store: UiStore) : ProxyRepository {
  override val profileLoaded =
    Remote.broadcasts.event.mapNotNull { if (it == Broadcasts.Event.ProfileLoaded) Unit else null }
  override var proxyLine by store::proxyLine
  override var proxySort by store::proxySort
  override var proxyExcludeNotSelectable by store::proxyExcludeNotSelectable
  override var proxyLastGroup by store::proxyLastGroup

  override suspend fun mode() = withCore {
    queryOverride(ProxyCore.OverrideSlot.Session).mode?.let { RoutingMode.valueOf(it.name) }
  }

  override suspend fun setMode(mode: RoutingMode?) = withCore {
    val slot = ProxyCore.OverrideSlot.Session
    patchOverride(
      slot,
      queryOverride(slot).copy(mode = mode?.let { TunnelState.Mode.valueOf(it.name) }),
    )
  }

  override suspend fun groupNames() = withCore { queryProxyGroupNames(proxyExcludeNotSelectable) }

  override suspend fun group(name: String, sort: ProxySort) = withCore {
    val group = queryProxyGroup(name, sort)
    ProxyGroup(
      group.type == RemoteProxy.Type.Selector,
      group.proxies.map {
        Proxy(it.name, it.title, it.subtitle, it.type.name, it.delay, it.isGroup)
      },
      group.now,
    )
  }

  override suspend fun select(group: String, name: String) = withCore {
    patchSelector(group, name)
  }

  override suspend fun healthCheck(group: String, name: String?) = withCore {
    if (name == null) healthCheck(group) else healthCheckProxy(group, name)
  }
}
