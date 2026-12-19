package com.github.kr328.clash.core.concord

import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import androidx.test.platform.app.InstrumentationRegistry
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ConfigurationOverride
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Test

class ConcordSmokeTest {
  private val context = InstrumentationRegistry.getInstrumentation().targetContext
  private val vpn =
    object : VpnService() {
      init {
        attachBaseContext(context)
      }

      override fun protect(socket: Int) = false
    }

  @Test
  fun nativeSession() = runBlocking {
    withTimeout(30_000) {
      val host = PlatformHost(vpn)
      check(!host.protect(42))
      check(
        host.resolvePackage(context.applicationInfo.uid)?.decodeToString() == context.packageName,
      )
      host.close()
      val schema = context.assets.open("api.json").bufferedReader().use { it.readText() }
      val checked = CheckedTransport(NativeTransport(), schema)
      ConcordClient(checked).use { client ->
        client.withSocketPair {
          val updates =
            client
              .watch("traffic.watch", buildJsonObject { put("intervalMs", 50) })
              .take(3)
              .toList()
          check(updates.first() is StreamUpdate.Snapshot)
          check(updates.drop(1).all { it is StreamUpdate.Batch && it.data.isNotEmpty() })
        }
        checked.assertComplete()
      }
    }
  }

  @Test
  fun disconnectWhileTunIsActive() = runBlocking {
    withTimeout(15_000) {
      ConcordClient().use { client ->
        client.withSocketPair(disconnect = true) {
          client.close()
          awaitCancellation()
        }
      }
    }
  }

  // Exercise descriptor transfer without asking Android to route any device traffic.
  private suspend fun ConcordClient.withSocketPair(
    disconnect: Boolean = false,
    block: suspend () -> Unit,
  ) {
    val (device, peer) = ParcelFileDescriptor.createSocketPair()
    peer.use {
      device.use {
        val failure = runCatching {
          val spec = Clash.Tun(vpn, 1500, listOf("172.19.0.1/30"), listOf("172.19.0.2")) { device }
          ConcordVpn(spec, init(context)).use { tun ->
            if (disconnect) {
              val dir = context.filesDir.resolve("imported/socket").apply { mkdirs() }
              dir.resolve("config.yaml").writeText(TEST_PROFILE)
              val runtime = ConcordRuntime(this, tun)
              runtime.run {
                repeat(2) {
                  runtime.load(dir, ConfigurationOverride(), ConfigurationOverride(), emptyMap())
                }
                block()
              }
            } else {
              tun.start(this)
              try {
                block()
              } finally {
                call("tun.stop")
              }
            }
          }
        }
          .exceptionOrNull()
        if (disconnect) check(failure is IOException) { "Expected disconnect, got $failure" }
        else if (failure != null) throw failure
      }
      val poll =
        StructPollfd().apply {
          fd = peer.fileDescriptor
          events = OsConstants.POLLIN.toShort()
        }
      check(
        Os.poll(arrayOf(poll), 2000) == 1 && poll.revents.toInt() and OsConstants.POLLHUP != 0,
      ) {
        "Concord retained the TUN descriptor"
      }
    }
  }
}
