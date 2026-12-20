package com.github.kr328.clash.proxy.vm

import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.RoutingMode
import kotlinx.coroutines.flow.Flow

internal data class Proxy(
  val name: String,
  val title: String,
  val subtitle: String,
  val type: String,
  val delay: Int,
  val isGroup: Boolean,
)

internal data class ProxyGroup(val selectable: Boolean, val proxies: List<Proxy>, val now: String)

internal interface ProxyRepository {
  val profileLoaded: Flow<Unit>
  var proxyLine: Int
  var proxyExcludeNotSelectable: Boolean
  var proxySort: ProxySort
  var proxyLastGroup: String

  suspend fun mode(): RoutingMode?

  suspend fun setMode(mode: RoutingMode?)

  suspend fun groupNames(): List<String>

  suspend fun group(name: String, sort: ProxySort): ProxyGroup

  suspend fun select(group: String, name: String): Boolean

  suspend fun healthCheck(group: String, name: String? = null)
}
