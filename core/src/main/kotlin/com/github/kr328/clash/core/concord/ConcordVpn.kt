package com.github.kr328.clash.core.concord

import android.os.ParcelFileDescriptor
import com.github.kr328.clash.core.Clash
import java.io.Closeable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal class ConcordVpn(private val spec: Clash.Tun, hello: JsonObject) : Closeable {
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
        put("address", strings(spec.addresses))
        put("dns", strings(spec.dns))
      },
    )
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
