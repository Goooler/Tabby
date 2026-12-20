package com.github.kr328.clash.core

import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.util.application
import com.github.kr328.clash.core.concord.ConcordClient
import com.github.kr328.clash.core.concord.ConcordRuntime
import com.github.kr328.clash.core.concord.ConcordVpn
import com.github.kr328.clash.core.concord.StreamUpdate
import com.github.kr328.clash.core.concord.Subscription
import com.github.kr328.clash.core.concord.appVersion
import com.github.kr328.clash.core.concord.init
import com.github.kr328.clash.core.concord.number
import com.github.kr328.clash.core.concord.prepareProfile
import com.github.kr328.clash.core.concord.providers
import com.github.kr328.clash.core.concord.strings
import com.github.kr328.clash.core.concord.text
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.FetchStatus
import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.Proxy
import com.github.kr328.clash.core.model.ProxyGroup
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.Traffic
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.model.UiConfiguration
import java.io.File
import java.io.FileNotFoundException
import java.net.InetSocketAddress
import java.util.Date
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

object ProxyCore {
  @Volatile private var runtime: ConcordRuntime? = null
  val onTunFault
    get() = checkNotNull(runtime).onTunFault

  val isForwarding: Boolean
    get() = runtime?.activeProfile != null

  private var session = ConfigurationOverride()
  private val json = Json { ignoreUnknownKeys = true }
  private val overrideFile by lazy {
    AtomicFile(application.filesDir.resolve("clash/override.json"))
  }

  enum class OverrideSlot {
    Persist,
    Session,
  }

  enum class CongestionController {
    CUBIC,
    Reno,
    BBR,
  }

  data class Tun(
    val service: VpnService,
    val mtu: Int,
    val addresses: List<String>,
    val dns: List<String>,
    val congestionController: CongestionController = CongestionController.CUBIC,
    val systemProxy: InetSocketAddress? = null,
    val establish: () -> ParcelFileDescriptor?,
  )

  suspend fun withRuntime(tun: Tun?, block: suspend () -> Unit) {
    ConcordClient().use { client ->
      val hello = client.init(application)
      currentCoroutineContext().ensureActive()
      tun
        ?.let { ConcordVpn(it, hello) }
        .use { vpn ->
          val engine = ConcordRuntime(client, vpn)
          try {
            engine.run {
              runtime = engine
              try {
                block()
              } finally {
                runtime = null
              }
            }
          } finally {
            clearOverride(OverrideSlot.Session)
          }
        }
    }
  }

  fun onTrimMemory(level: Int) {
    runtime?.memory?.trim(level)
  }

  fun onLowMemory() {
    runtime?.memory?.lowMemory()
  }

  suspend fun queryCoreVersion(): String {
    runtime?.let {
      return it.client.serverVersion
    }
    return ConcordClient().use { client ->
      withTimeout(5.seconds) { client.hello(application.appVersion) }
      client.serverVersion
    }
  }

  fun queryTunnelState() = TunnelState(runtime?.mode ?: TunnelState.Mode.Rule)

  val traffic
    get() = checkNotNull(runtime).traffic.asStateFlow()

  fun queryTrafficNow() = runtime?.traffic?.value?.now ?: Traffic(0)

  fun queryTrafficTotal() = runtime?.traffic?.value?.total ?: Traffic(0)

  suspend fun notifyDnsChanged(dns: List<String>, interfaceChanged: Boolean) {
    runtime
      ?.client
      ?.call(
        "network.update",
        buildJsonObject {
          put("dnsServers", strings(dns))
          put("interfaceChanged", interfaceChanged)
        },
      )
  }

  fun queryGroupNames(excludeNotSelectable: Boolean): List<String> =
    runtime?.let { it.proxies.names(it.mode, excludeNotSelectable) }.orEmpty()

  fun queryGroup(name: String, sort: ProxySort): ProxyGroup =
    runtime?.proxies?.group(name, sort) ?: ProxyGroup(Proxy.Type.Unknown, emptyList(), "")

  suspend fun healthCheck(name: String) {
    withTimeout(2.minutes) { runtime?.request { it.proxies.test(name) } }
  }

  suspend fun healthCheckProxy(groupName: String, proxyName: String) {
    withTimeout(1.minutes) { runtime?.request { it.proxies.test(groupName, proxyName) } }
  }

  // The synchronous IPC methods run on Binder workers. The reply pump runs independently.
  private fun <T> blocking(default: T, action: suspend (ConcordRuntime) -> T): T {
    val current = runtime ?: return default
    return try {
      runBlocking { withTimeout(10.seconds) { current.request(action) } }
    } catch (e: Exception) {
      Logger.w("Concord request failed", e)
      default
    }
  }

  fun patchSelector(profile: String, selector: String, name: String) =
    blocking(false) { it.select(profile, selector, name) }

  suspend fun fetchAndValid(
    path: File,
    url: String,
    force: Boolean,
    reportStatus: (FetchStatus) -> Unit,
  ) =
    withContext(Dispatchers.IO) {
      val subscription = Subscription(application, reportStatus)
      subscription.fetch(path, url, force)
      ConcordClient().use { client ->
        client.init(application)
        client.prepareProfile(
          path,
          queryOverride(OverrideSlot.Persist),
          ConfigurationOverride(),
          emptyMap(),
          subscription,
        )
      }
    }

  suspend fun load(path: File, selections: Map<String, String>) {
    checkNotNull(runtime).load(path, queryOverride(OverrideSlot.Persist), selections) {
      queryOverride(OverrideSlot.Session)
    }
  }

  fun queryProviders(): List<Provider> = blocking(emptyList()) { it.client.providers() }

  suspend fun updateProvider(type: Provider.Type, name: String) {
    withTimeout(2.minutes) { checkNotNull(runtime).request { it.updateProvider(type, name) } }
  }

  @Synchronized
  fun queryOverride(slot: OverrideSlot): ConfigurationOverride {
    if (slot == OverrideSlot.Session) return session
    return try {
      json.decodeFromString(overrideFile.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
      ConfigurationOverride()
    }
  }

  // Return true if the service should rebuild the merged profile.
  fun patchOverride(slot: OverrideSlot, configuration: ConfigurationOverride): Boolean {
    val mode = storeOverride(slot, configuration) ?: return true
    // Never hold the override monitor while waiting for a load or a Binder-initiated RPC.
    return !blocking(false) { engine ->
      engine.patchMode(mode) { queryOverride(OverrideSlot.Session) === configuration }
      true
    }
  }

  @Synchronized
  private fun storeOverride(
    slot: OverrideSlot,
    configuration: ConfigurationOverride,
  ): TunnelState.Mode? {
    if (slot == OverrideSlot.Session) {
      val old = session
      session = configuration
      return configuration.mode?.takeIf { old.copy(mode = it) == configuration }
    }
    val data = json.encodeToString(configuration).encodeToByteArray()
    val file = overrideFile.startWrite()
    try {
      file.write(data)
      overrideFile.finishWrite(file)
    } catch (e: Exception) {
      overrideFile.failWrite(file)
      throw e
    }
    return null
  }

  @Synchronized
  fun clearOverride(slot: OverrideSlot) {
    if (slot == OverrideSlot.Session) session = ConfigurationOverride() else overrideFile.delete()
  }

  fun queryConfiguration(): UiConfiguration = blocking(UiConfiguration()) { it.configuration() }

  fun subscribeLogcat(): Flow<LogMessage> = flow {
    ConcordClient().use { client ->
      client.hello(application.appVersion)
      client
        .watch(
          "log.watch",
          buildJsonObject {
            put("level", "debug")
            put("ignoreLogLevel", true)
          },
        )
        .collect { update ->
          if (update is StreamUpdate.Batch)
            for (item in update.data) {
              val log = item.jsonObject
              val level =
                LogMessage.Level.entries.firstOrNull { it.name.equals(log.text("level"), true) }
                  ?: LogMessage.Level.Unknown
              emit(LogMessage(level, log.text("text").orEmpty(), Date(log.number("time"))))
            }
        }
    }
  }
}
