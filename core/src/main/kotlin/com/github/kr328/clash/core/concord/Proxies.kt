package com.github.kr328.clash.core.concord

import co.touchlab.kermit.Logger
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.Proxy
import com.github.kr328.clash.core.model.ProxyGroup
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.TunnelState
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private fun JsonObject.named(key: String) =
  array(key).map { it.jsonObject }.associateBy { it.getValue("name").jsonPrimitive.content }

internal class Proxies(private val client: ConcordClient) {
  private data class Snapshot(
    val groups: Map<String, JsonObject> = emptyMap(),
    val nodes: Map<String, JsonObject> = emptyMap(),
    val order: List<String> = emptyList(),
    val delays: ConcurrentHashMap<String, Int> = ConcurrentHashMap(),
  )

  private val updates = Mutex()
  @Volatile private var snapshot = Snapshot()

  suspend fun refresh() = updates.withLock {
    val data = client.call("proxy.groups").jsonObject
    snapshot =
      Snapshot(
        groups = data.named("groups"),
        nodes = data.named("nodes"),
        order = data.array("order").map { it.jsonPrimitive.content },
        delays = snapshot.delays,
      )
  }

  suspend fun watch() {
    client.watch("proxy.watch").collect {
      // Re-read on deltas so removals, ordering and nested group changes are applied together.
      refresh()
    }
  }

  suspend fun reset() = updates.withLock { snapshot = Snapshot() }

  suspend fun updateNetwork(clearDelays: Boolean, update: suspend () -> Unit) = updates.withLock {
    // Readers don't take the mutex. Publish a copy before the RPC can invalidate old probes.
    val previous = snapshot
    snapshot = previous.copy(delays = ConcurrentHashMap(previous.delays))
    try {
      update()
    } catch (e: Exception) {
      // Probes already in flight still write to the original map.
      snapshot = previous
      throw e
    }
    if (clearDelays) snapshot = previous.copy(delays = ConcurrentHashMap())
  }

  fun names(mode: TunnelState.Mode, selectable: Boolean): List<String> {
    if (mode == TunnelState.Mode.Direct) return emptyList()
    val current = snapshot
    val groups = current.groups
    return current.order.filter { name ->
      val group = groups[name] ?: return@filter false
      if (name == "GLOBAL") mode == TunnelState.Mode.Global
      else !group.flag("hidden") && (!selectable || group.text("type") == "Selector")
    }
  }

  fun group(name: String, sort: ProxySort): ProxyGroup {
    val current = snapshot
    val groups = current.groups
    val nodes = current.nodes
    val group = groups[name] ?: return ProxyGroup(Proxy.Type.Unknown, emptyList(), "")
    val members =
      group.array("all").map {
        val key = it.jsonPrimitive.content
        val type = (groups[key] ?: nodes[key])?.text("type") ?: "Unknown"
        Proxy(key, key, type, Proxy.Type(type), current.delays[key] ?: Int.MAX_VALUE, key in groups)
      }
    val sorted =
      when (sort) {
        ProxySort.Default -> members
        ProxySort.Title -> members.sortedBy { it.title }
        ProxySort.Delay -> members.sortedBy { it.delay }
      }
    return ProxyGroup(Proxy.Type(group.text("type").orEmpty()), sorted, group.text("now").orEmpty())
  }

  suspend fun select(group: String, name: String) {
    // Only close connections that were already using this group before the switch.
    val connections = client.watch("connection.watch").first() as StreamUpdate.Snapshot
    val ids =
      connections.value
        ?.jsonObject
        ?.array("connections")
        .orEmpty()
        .map { it.jsonObject }
        .filter { JsonPrimitive(group) in it.array("chains") }
        .map { it.getValue("id") }
    val result =
      client
        .call(
          "proxy.select",
          buildJsonObject {
            put("group", group)
            put("proxy", name)
          },
        )
        .jsonObject
    if (result.flag("changed") && ids.isNotEmpty()) {
      try {
        client.call("connection.close", buildJsonObject { put("ids", JsonArray(ids)) })
      } catch (e: IOException) {
        Logger.w("Failed to close connections after selector change", e)
      }
    }
    refresh()
  }

  suspend fun test(group: String, proxy: String? = null) {
    val current = updates.withLock { snapshot }
    val info = checkNotNull(current.groups[group]) { "Unknown group $group" }
    val params = buildJsonObject {
      info.text("testUrl")?.takeIf(String::isNotBlank)?.let { put("url", it) }
      info.text("expectedStatus")?.takeIf(String::isNotBlank)?.let { put("expected", it) }
      if (proxy != null) put("proxy", proxy) else put("proxies", info.getValue("all"))
    }
    fun record(result: JsonObject) {
      val value = result.number("value").toInt()
      current.delays[result.getValue("name").jsonPrimitive.content] =
        if (value > 0) value else Int.MAX_VALUE
    }
    if (proxy != null) record(client.call("delay.test", params).jsonObject)
    else
      client.watch("delay.run", params).first { update ->
        update is StreamUpdate.Batch &&
          update.data.any {
            val result = it.jsonObject
            if (result.text("type") == "done") true
            else {
              record(result)
              false
            }
          }
      }
    refresh()
  }
}

internal suspend fun ConcordClient.providers(): List<Provider> =
  call("provider.list").jsonObject.array("providers").map { item ->
    val info = item.jsonObject
    Provider(
      info.getValue("name").jsonPrimitive.content,
      if (info.text("type") == "rule") Provider.Type.Rule else Provider.Type.Proxy,
      Provider.VehicleType.entries.firstOrNull { it.name.equals(info.text("vehicleType"), true) }
        ?: Provider.VehicleType.Compatible,
      info.number("updatedAt"),
    )
  }
