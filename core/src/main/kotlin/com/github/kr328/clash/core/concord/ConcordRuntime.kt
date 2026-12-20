package com.github.kr328.clash.core.concord

import co.touchlab.kermit.Logger
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.Traffic
import com.github.kr328.clash.core.model.TrafficSnapshot
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.model.UiConfiguration
import java.io.File
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal class ConcordRuntime(
  val client: ConcordClient,
  private val vpn: ConcordVpn?,
  private val engineStates: () -> Flow<StreamUpdate> = { client.watch("engine.state") },
) {
  private val changes = Mutex()
  val proxies = Proxies(client)
  val memory = MemoryPressure()
  val traffic = MutableStateFlow(TrafficSnapshot())

  @Volatile
  var mode = TunnelState.Mode.Rule
    private set

  @Volatile
  var activeProfile: String? = null
    private set

  private var ignoredSettings = emptyList<String>()
  private var applied = false
  private var tunMonitor: Job? = null
  private val faults = Channel<Unit>(Channel.CONFLATED)
  val onTunFault
    get() = faults.onReceive

  private lateinit var scope: CoroutineScope

  suspend fun run(block: suspend () -> Unit) = coroutineScope {
    // Concord can deadlock if the last route subscriber leaves during engine.stop.
    // Keep the native subscription through shutdown even when the service is cancelled.
    val lifetime = coroutineContext.job
    try {
      client.whileConnected {
        coroutineScope {
          scope = this
          client.call("traffic.reset")
          launch { memory.collect(client::reportPressure) }
          launch { proxies.watch(lifetime) }
          launch {
            client.watch("traffic.watch").collect { update ->
              val data =
                when (update) {
                  is StreamUpdate.Snapshot -> update.value
                  is StreamUpdate.Batch -> update.data.lastOrNull()
                }?.jsonObject ?: return@collect
              traffic.value =
                TrafficSnapshot(
                  Traffic(data.number("up"), data.number("down")),
                  Traffic(data.number("totalUp"), data.number("totalDown")),
                )
            }
          }
          try {
            block()
          } finally {
            coroutineContext.cancelChildren()
          }
        }
      }
    } finally {
      withContext(NonCancellable) {
        changes.withLock {
          activeProfile = null
          if (applied) shutdown()
        }
      }
    }
  }

  suspend fun load(
    dir: File,
    persistent: ConfigurationOverride,
    session: ConfigurationOverride,
    selections: Map<String, String>,
  ) = load(dir, persistent, selections) { session }

  suspend fun load(
    dir: File,
    persistent: ConfigurationOverride,
    selections: Map<String, String>,
    session: () -> ConfigurationOverride,
  ) {
    changes.withLock {
      // A mode change may have completed while this reload waited for the mutex.
      client.prepareProfile(
        dir,
        persistent,
        session(),
        selections,
        systemProxy = vpn?.systemProxy,
      ) { params, ignored ->
        // A rejected embedded apply can install DIRECT before its error is delivered.
        // Never let a live listener or inherited TUN observe that intermediate state.
        tunMonitor?.cancel()
        activeProfile = null
        try {
          withTimeout(1.minutes) {
            if (applied) pause(client)
            applied = true
            val general = client.applyProfile(params)
            mode =
              Json.decodeFromJsonElement(TunnelState.Mode.serializer(), general.getValue("mode"))
            proxies.reset()
            proxies.refresh()
            if (vpn != null) vpn.start(client) else client.call("engine.start")
            ignoredSettings = ignored
            activeProfile = dir.name
            if (vpn != null) tunMonitor = scope.launch { monitorTun() }
          }
        } catch (e: Exception) {
          // Cancellation of the service is handled by run's finally block. Otherwise
          // also retire any controller, DNS and workers left by a partial commit.
          currentCoroutineContext().ensureActive()
          withTimeout(5.seconds) { retire(client) }
          proxies.reset()
          throw e
        }
      }
    }
  }

  private suspend fun monitorTun() {
    engineStates()
      .retryWhen { cause, _ ->
        if (cause !is RpcException) return@retryWhen false
        Logger.w("Retrying the Concord TUN monitor", cause)
        delay(1.seconds)
        true
      }
      .first { it.hasTunFault() }
    changes.withLock {
      // A successful reload cancels the old monitor under this same lock, even
      // when a late event belongs to a previous load of the same profile.
      currentCoroutineContext().ensureActive()
      activeProfile = null
      Logger.e("Concord reported a TUN fault. Blocking VPN traffic.")
      faults.trySend(Unit)
      try {
        withTimeout(5.seconds) { retire(client) }
      } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        Logger.w("Unable to retire the failed TUN", e)
      }
      proxies.reset()
    }
  }

  suspend fun configuration(): UiConfiguration = changes.withLock {
    if (activeProfile == null) return@withLock UiConfiguration()
    Json.decodeFromJsonElement(UiConfiguration.serializer(), client.call("core.lastWarnings"))
      .copy(ignoredSettings = ignoredSettings)
  }

  suspend fun patchMode(value: TunnelState.Mode, isCurrent: () -> Boolean = { true }) =
    changes.withLock {
      if (!isCurrent()) return@withLock
      check(activeProfile != null)
      client.call(
        "config.patch",
        buildJsonObject {
          put("mode", Json.encodeToJsonElement(TunnelState.Mode.serializer(), value))
        },
      )
      mode = value
    }

  suspend fun select(profile: String, group: String, name: String): Boolean = changes.withLock {
    if (activeProfile != profile) return@withLock false
    proxies.select(group, name)
    true
  }

  suspend fun updateProvider(type: Provider.Type, name: String) = changes.withLock {
    check(activeProfile != null)
    require(client.providers().singleOrNull { it.name == name }?.type == type) {
      "Unknown or ambiguous provider: $name"
    }
    client.call("provider.update", buildJsonObject { put("name", name) })
    proxies.refresh()
  }

  // Requests originate in the Binder service, whose lifetime can outlast this VPN session.
  // Cancel pending work when either the caller or the runtime stops.
  suspend fun <T> request(action: suspend (ConcordRuntime) -> T): T {
    val work = scope.async { runCatching { action(this@ConcordRuntime) } }
    return try {
      work.await().getOrThrow()
    } finally {
      work.cancel()
    }
  }

  private suspend fun pause(connection: ConcordClient) {
    if (vpn != null) connection.call("tun.stop")
    connection.call("engine.stop")
    connection.call("connection.close", buildJsonObject { put("all", true) })
  }

  private suspend fun shutdown() {
    try {
      withTimeout(5.seconds) { retire(client, clearNetwork = true) }
    } catch (e: Exception) {
      Logger.w("Reopening Concord session for cleanup", e)
      withTimeout(5.seconds) {
        ConcordClient().use { recovery ->
          recovery.hello(client.clientVersion)
          retire(recovery, clearNetwork = true)
        }
      }
    }
  }

  private suspend fun retire(connection: ConcordClient, clearNetwork: Boolean = false) {
    pause(connection)
    // This ABI has no shutdown RPC. Replacing the profile retires provider workers and DNS.
    val idle = client.home.resolve("idle.yaml")
    idle.writeText("rules:\n  - MATCH,REJECT\n")
    connection.call(
      "config.apply",
      buildJsonObject {
        put("profile", profileRef(idle))
        putJsonObject("overlay") {
          put("mode", "rule")
          put("geo-auto-update", false)
          putJsonObject("dns") {
            put("enable", false)
            put("listen", "")
          }
          putJsonObject("profile") {
            put("store-selected", false)
            put("store-fake-ip", false)
          }
        }
        putJsonObject("host") {
          put("externalController", "")
          put("secret", "")
        }
      },
    )
    if (clearNetwork)
      connection.call("network.update", buildJsonObject { put("dnsServers", strings(emptyList())) })
    connection.call("core.releaseMemory")
  }
}

internal fun StreamUpdate.hasTunFault(): Boolean {
  val states =
    when (this) {
      is StreamUpdate.Snapshot -> listOfNotNull(value)
      is StreamUpdate.Batch -> data
    }
  return states.any { status ->
    status.jsonObject.array("faults").any { it.jsonObject.text("service") == "tun" }
  }
}
