package com.github.kr328.clash.core.concord

import android.os.ParcelFileDescriptor
import com.github.kr328.clash.core.Clash
import java.io.Closeable
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal class ConcordVpn(private val spec: Clash.Tun, hello: JsonObject) : Closeable {
  val systemProxy = spec.systemProxy
  private val host: PlatformHost
  private var device: ParcelFileDescriptor? = null

  init {
    val capabilities = hello.obj("platform").array("capabilities")
    check(
      JsonPrimitive("tun.inherited") in capabilities &&
        JsonPrimitive("host.protect") in capabilities,
    )
    host = PlatformHost(spec.service)
    if (!NativeBridge.setHost(host)) {
      host.close()
      error("Cannot register the VPN host")
    }
  }

  suspend fun start(client: ConcordClient) {
    // Retain the Android side while switching profiles. With no reader the VPN drops traffic.
    val owner =
      device ?: checkNotNull(spec.establish()) { "VPN permission denied" }.also { device = it }
    val handle = owner.dup().use { NativeBridge.adoptFd(it.detachFd()) }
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
      device?.close()
    } finally {
      try {
        check(NativeBridge.setHost(null))
      } finally {
        host.close()
      }
    }
  }
}
