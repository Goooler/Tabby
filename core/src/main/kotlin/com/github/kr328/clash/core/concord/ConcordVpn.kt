package com.github.kr328.clash.core.concord

import android.os.ParcelFileDescriptor
import com.github.kr328.clash.core.ProxyCore
import java.io.Closeable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal class ConcordVpn(private val spec: ProxyCore.Tun, hello: JsonObject) : Closeable {
  val systemProxy = spec.systemProxy
  private val host: PlatformHost
  private val device: ParcelFileDescriptor

  init {
    val capabilities = hello.obj("platform").array("capabilities")
    check(
      JsonPrimitive("tun.inherited") in capabilities &&
        JsonPrimitive("host.protect") in capabilities,
    )
    // Capture routes before the first profile read. Until a valid commit starts the
    // reader, Android keeps sending covered traffic to this descriptor.
    device = checkNotNull(spec.establish()) { "VPN permission denied" }
    try {
      host = PlatformHost(spec.service)
      if (!NativeBridge.setHost(host)) {
        host.close()
        error("Cannot register the VPN host")
      }
    } catch (failure: Throwable) {
      device.close()
      throw failure
    }
  }

  suspend fun start(client: ConcordClient) {
    currentCoroutineContext().ensureActive()
    val handle = device.dup().use { NativeBridge.adoptFd(it.detachFd()) }
    check(handle != 0L) { "Cannot transfer TUN descriptor" }
    client.call(
      "tun.start",
      buildJsonObject {
        putJsonObject("source") {
          put("kind", "inherited")
          put("handle", handle)
        }
        put("mtu", spec.mtu)
        put("congestionController", spec.congestionController.name.lowercase())
        put("address", strings(spec.addresses))
        put("dns", strings(spec.dns))
      },
    )
    if (systemProxy != null) {
      val state = client.watch("engine.state").first() as StreamUpdate.Snapshot
      val fault =
        state.value
          ?.jsonObject
          ?.array("faults")
          ?.map { it.jsonObject }
          ?.firstOrNull {
            it.text("name") == SYSTEM_PROXY_NAME ||
              it.text("address") == "${systemProxy.hostString}:${systemProxy.port}"
          }
      check(fault == null) { "System HTTP proxy failed to start: ${fault?.text("reason")}" }
    }
  }

  override fun close() {
    try {
      device.close()
    } finally {
      try {
        check(NativeBridge.setHost(null))
      } finally {
        host.close()
      }
    }
  }
}
