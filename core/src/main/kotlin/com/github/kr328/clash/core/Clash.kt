package com.github.kr328.clash.core

import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.github.kr328.clash.core.concord.ConcordClient
import com.github.kr328.clash.core.concord.withTun
import com.github.kr328.clash.core.model.AgeKeyPair
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.FetchStatus
import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.ProxyGroup
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.Traffic
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.model.UiConfiguration
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel

// Keep forwarding disabled until Phase 2 can apply a validated profile (#488).
object Clash {
  val coreVersion = BuildConfig.CONCORD_VERSION

  val unavailableReason: String?
    get() = "Concord profile loading is not available yet"

  private fun unavailable(): Nothing = throw UnsupportedOperationException(unavailableReason)

  enum class OverrideSlot {
    Persist,
    Session,
  }

  fun reset(): Unit = unavailable()

  fun forceGc() {}

  fun suspendCore(suspended: Boolean): Unit = unavailable()

  fun queryTunnelState(): TunnelState = unavailable()

  fun queryTrafficNow(): Traffic = Traffic(0)

  fun queryTrafficTotal(): Traffic = Traffic(0)

  fun notifyDnsChanged(dns: List<String>): Unit = unavailable()

  fun notifyTimeZoneChanged(name: String, offset: Int): Unit = unavailable()

  fun notifyInstalledAppsChanged(uids: List<Pair<Int, String>>): Unit = unavailable()

  suspend fun withTun(
    vpn: VpnService,
    mtu: Int,
    addresses: List<String>,
    dns: List<String>,
    establish: () -> ParcelFileDescriptor?,
    block: suspend () -> Unit,
  ) {
    ConcordClient().use { it.withTun(vpn, mtu, addresses, dns, establish, block) }
  }

  fun startHttp(listenAt: String): String? = unavailable()

  fun stopHttp(): Unit = unavailable()

  fun queryGroupNames(excludeNotSelectable: Boolean): List<String> = emptyList()

  fun queryGroup(name: String, sort: ProxySort): ProxyGroup = unavailable()

  fun healthCheck(name: String): CompletableDeferred<Unit> = unavailable()

  fun healthCheckProxy(groupName: String, proxyName: String): CompletableDeferred<Unit> =
    unavailable()

  fun healthCheckAll(): Unit = unavailable()

  fun patchSelector(selector: String, name: String): Boolean = unavailable()

  suspend fun fetchAndValid(
    path: File,
    url: String,
    force: Boolean,
    ageSecretKey: String? = null,
    reportStatus: (FetchStatus) -> Unit,
  ): Unit = unavailable()

  suspend fun load(path: File, ageSecretKey: String? = null): Unit = unavailable()

  fun queryProviders(): List<Provider> = emptyList()

  fun updateProvider(type: Provider.Type, name: String): CompletableDeferred<Unit> = unavailable()

  fun queryOverride(slot: OverrideSlot): ConfigurationOverride = ConfigurationOverride()

  fun patchOverride(slot: OverrideSlot, configuration: ConfigurationOverride): Unit = unavailable()

  fun clearOverride(slot: OverrideSlot): Unit = unavailable()

  fun queryConfiguration(): UiConfiguration = UiConfiguration()

  fun subscribeLogcat(): ReceiveChannel<LogMessage> = Channel<LogMessage>().apply { cancel() }

  fun genX25519KeyPair(): AgeKeyPair = unavailable()

  fun genHybridKeyPair(): AgeKeyPair = unavailable()

  fun verifySecretKeys(vararg secretKeys: String): Boolean = secretKeys.isEmpty()

  fun toPublicKeys(vararg secretKeys: String): List<String> = unavailable()

  fun verifyPublicKeys(vararg publicKeys: String): Boolean = publicKeys.isEmpty()
}
