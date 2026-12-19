package com.github.kr328.clash.core.concord

import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

// The host and inherited descriptors belong to the process, not to an RPC session.
private val vpnLock = Mutex()

internal suspend fun ConcordClient.withTun(
  vpn: VpnService,
  mtu: Int,
  addresses: List<String>,
  dns: List<String>,
  establish: () -> ParcelFileDescriptor?,
  block: suspend () -> Unit,
) = vpnLock.withLock {
  val home = vpn.filesDir.resolve("clash").apply { mkdirs() }
  val version = vpn.packageManager.getPackageInfo(vpn.packageName, 0).versionName ?: "unknown"
  val hello = withTimeout(15_000) { initialize(home.absolutePath, Build.VERSION.SDK_INT, version) }
  val capabilities = hello.getValue("platform").jsonObject.getValue("capabilities").jsonArray
  check(
    JsonPrimitive("tun.inherited") in capabilities && JsonPrimitive("host.protect") in capabilities,
  )
  check(NativeBridge.setHost(PlatformHost(vpn))) { "Cannot register the VPN host" }
  try {
    val device = checkNotNull(establish()) { "Establish VPN rejected by system" }
    val handle = device.use {
      // adoptFd owns the detached fd even if it returns zero.
      NativeBridge.adoptFd(it.detachFd()).also { id -> check(id != 0L) }
    }
    try {
      withTimeout(15_000) {
        call(
          "tun.start",
          buildJsonObject {
            putJsonObject("source") {
              put("kind", "inherited")
              put("handle", handle)
            }
            put("mtu", mtu)
            put("address", JsonArray(addresses.map(::JsonPrimitive)))
            put("dns", JsonArray(dns.map(::JsonPrimitive)))
          },
        )
      }
      whileConnected(block)
    } finally {
      // Also clears an adopted handle if cancellation raced with tun.start.
      withContext(NonCancellable) {
        val stopped =
          try {
            withTimeoutOrNull(2_000) { call("tun.stop") }
          } catch (_: IOException) {
            null
          }
        // Closing a session does not stop the process-wide TUN or free unclaimed handles.
        if (stopped == null) {
          withTimeout(2_000) {
            ConcordClient().use { recovery ->
              recovery.hello(version)
              recovery.call("tun.stop")
            }
          }
        }
      }
    }
  } finally {
    check(NativeBridge.setHost(null))
  }
}
