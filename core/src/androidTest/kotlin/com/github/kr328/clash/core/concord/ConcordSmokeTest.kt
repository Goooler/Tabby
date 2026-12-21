package com.github.kr328.clash.core.concord

import android.net.VpnService
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsAtLeast
import assertk.assertions.each
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEmpty
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import assertk.assertions.prop
import com.github.kr328.clash.core.ProxyCore
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.UiConfiguration
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import kotlinx.parcelize.parcelableCreator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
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
    withTimeout(30.seconds) {
      val host = PlatformHost(vpn)
      assertThat(host.protect(42)).isFalse()
      assertThat(host.resolvePackage(context.applicationInfo.uid)?.decodeToString())
        .isEqualTo(context.packageName)
      host.close()
      val schema = context.assets.open("api.json").bufferedReader().use { it.readText() }
      val checked = CheckedTransport(NativeTransport(), schema)
      ConcordClient(checked).use { client ->
        client.withSocketPair {
          client.reportPressure(1)
          client.reportPressure(2)
          client.reportPressure(3)
          val updates =
            client
              .watch("traffic.watch", buildJsonObject { put("intervalMs", 50) })
              .take(3)
              .toList()
          assertThat(updates.first()).isInstanceOf<StreamUpdate.Snapshot>()
          assertThat(updates.drop(1)).each {
            it.isInstanceOf<StreamUpdate.Batch>().prop(StreamUpdate.Batch::data).isNotEmpty()
          }
        }
        checked.assertComplete()
      }
    }
  }

  @Test
  fun duplicateIdsStayReservedUntilWatchCancellation() = runBlocking {
    withTimeout(5.seconds) {
      NativeTransport().use { wire ->
        suspend fun request(id: Int, method: String, params: String = "{}"): JsonObject {
          val frame = """{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}"""
          check(wire.send(frame.encodeToByteArray()))
          return Json.parseToJsonElement(wire.frames.first().decodeToString()).jsonObject
        }
        val hello = """{"protocol":{"min":1,"max":1},"client":{"name":"Tabby","version":"test"}}"""
        assertThat(request(1, "core.hello", hello).obj("result").number("protocol")).isEqualTo(1L)
        val watch = request(2, "route.watch", """{"credit":0}""")
        assertThat(watch.obj("result")["sub"]).isNotNull()
        for (method in listOf("engine.state", "unknown.method")) {
          val duplicate = request(2, method)
          assertThat(duplicate["id"]).isEqualTo(JsonNull)
          assertThat(duplicate.obj("error").number("code")).isEqualTo(-32600L)
        }
        val cancel = """{"jsonrpc":"2.0","method":"$/cancel","params":{"id":2}}"""
        check(wire.send(cancel.encodeToByteArray()))
        // The stream task releases its ID asynchronously after cancellation.
        var reply = request(2, "core.hello", hello)
        while (reply["id"] == JsonNull) {
          delay(10.milliseconds)
          reply = request(2, "core.hello", hello)
        }
        assertThat(reply.number("id")).isEqualTo(2L)
        assertThat(reply.obj("result").number("protocol")).isEqualTo(1L)
      }
    }
  }

  @Test
  fun lastRouteSubscriberCanLeaveBeforeStop() = runBlocking {
    withTimeout(30.seconds) {
      ConcordClient().use { client ->
        client.init(context)
        for (method in listOf("proxy.watch", "route.watch")) {
          // The last subscriber used to race the route reset in engine.stop (Concord #35).
          repeat(256) {
            client.watch(method).first()
            client.call("engine.stop")
          }
          ConcordClient().use { second ->
            second.hello(client.clientVersion)
            assertThat(second.serverVersion).isEqualTo(client.serverVersion)
          }
        }
      }
    }
  }

  @Test
  fun shutdownRetiresTheProfileOnReturnAndCancellation() = runBlocking {
    withTimeout(15.seconds) {
      val dir = context.filesDir.resolve("imported/shutdown").apply { mkdirs() }
      dir.resolve("config.yaml").writeText(TEST_PROFILE)
      for (cancel in listOf(false, true)) {
        ConcordClient().use { client ->
          client.init(context)
          val runtime = ConcordRuntime(client, null)
          val port = ServerSocket(0).use { it.localPort }
          val ready = CompletableDeferred<Unit>()
          val service = launch {
            runtime.run {
              runtime.load(
                dir,
                ConfigurationOverride(mixedPort = port),
                ConfigurationOverride(),
                emptyMap(),
              )
              ready.complete(Unit)
              if (cancel) awaitCancellation()
            }
          }
          ready.await()
          if (cancel) service.cancelAndJoin() else service.join()
          assertThat(runtime.activeProfile).isNull()
          assertThat(client.call("config.general").jsonObject.number("mixedPort")).isEqualTo(0L)
        }
      }
    }
  }

  @Test
  fun disconnectWhileTunIsActive() = runBlocking {
    withTimeout(15.seconds) {
      ConcordClient().use { client ->
        client.withSocketPair(disconnect = true) {
          client.close()
          awaitCancellation()
        }
      }
    }
  }

  @Test
  fun invalidFirstProfileRetainsVpnUntilRecovery() = runBlocking {
    withTimeout(30.seconds) {
      val dir = context.filesDir.resolve("imported/blocked").apply { mkdirs() }
      val file = dir.resolve("config.yaml")
      file.writeText("proxies: [")
      val port = ServerSocket(0).use { it.localPort }
      val (device, peer) = ParcelFileDescriptor.createSocketPair()
      peer.use {
        var established = false
        val spec =
          ProxyCore.Tun(vpn, 1500, listOf("172.19.0.1/30"), listOf("172.19.0.2")) {
            assertThat(established, "VPN before recovery").isFalse()
            established = true
            device
          }
        ConcordClient().use { client ->
          ConcordVpn(spec, client.init(context)).use { tun ->
            val runtime = ConcordRuntime(client, tun)
            runtime.run {
              assertThat(established, "VPN before profile validation").isTrue()
              suspend fun load() =
                runtime.load(
                  dir,
                  ConfigurationOverride(mixedPort = port),
                  ConfigurationOverride(),
                  emptyMap(),
                )
              repeat(2) {
                assertThat(runCatching { load() }).isFailure()
                assertThat(runtime.activeProfile).isNull()
                assertThat(device.fileDescriptor.valid()).isTrue()
                ServerSocket(port).close()
              }
              file.writeText(TEST_PROFILE)
              load()
              assertThat(runtime.activeProfile).isEqualTo(dir.name)
              Socket("127.0.0.1", port).close()
            }
          }
        }
        assertThat(device.fileDescriptor.valid()).isFalse()
        ServerSocket(port).close()
      }
    }
  }

  @Test
  fun tunFaultBlocksUntilReloadAndIgnoresRetiredReaders() = runBlocking {
    withTimeout(30.seconds) {
      val dir = context.filesDir.resolve("imported/fault").apply { mkdirs() }
      dir.resolve("config.yaml").writeText(TEST_PROFILE)
      val port = ServerSocket(0).use { it.localPort }
      val (device, peer) = ParcelFileDescriptor.createSocketPair()
      peer.use {
        val spec =
          ProxyCore.Tun(vpn, 1500, listOf("172.19.0.1/30"), listOf("172.19.0.2")) { device }
        ConcordClient().use { client ->
          ConcordVpn(spec, client.init(context)).use { tun ->
            // Only engine.state is synthetic. Use the native reader and listener for each load.
            val watches = Channel<Channel<StreamUpdate>>(Channel.UNLIMITED)
            val runtime =
              ConcordRuntime(client, tun) {
                Channel<StreamUpdate>(Channel.UNLIMITED)
                  .also { watches.trySend(it) }
                  .consumeAsFlow()
              }
            runtime.run {
              suspend fun load(): Channel<StreamUpdate> {
                runtime.load(
                  dir,
                  ConfigurationOverride(mixedPort = port),
                  ConfigurationOverride(),
                  emptyMap(),
                )
                return watches.receive()
              }
              val fault =
                StreamUpdate.Snapshot(
                  Json.parseToJsonElement(
                    """{"state":"running","faults":[{"service":"tun","reason":"other","message":"read failed"}]}""",
                  ),
                )
              val old = load()
              val current = load()
              assertThat(old.receiveCatching().isClosed).isTrue()
              assertThat(old.trySend(fault).isFailure).isTrue()
              assertThat(runtime.activeProfile).isEqualTo(dir.name)
              current.send(fault)
              select<Unit> { runtime.onTunFault {} }
              assertThat(runtime.activeProfile).isNull()
              assertThat(device.fileDescriptor.valid()).isTrue()
              runtime.configuration() // Wait for listener retirement under the profile lock.
              ServerSocket(port).close()
              load()
              assertThat(runtime.activeProfile).isEqualTo(dir.name)
              Socket("127.0.0.1", port).close()
              assertThat(device.fileDescriptor.valid()).isTrue()
            }
          }
        }
        assertThat(device.fileDescriptor.valid()).isFalse()
        ServerSocket(port).close()
      }
    }
  }

  @Test
  fun systemProxyDoesNotBypassGlobalAuthentication() = runBlocking {
    withTimeout(30.seconds) {
      val dir = context.filesDir.resolve("imported/proxy").apply { mkdirs() }
      dir.resolve("config.yaml").writeText(TEST_PROFILE.replace("MATCH,Pick", "MATCH,DIRECT"))
      val loopback = InetAddress.getByName("127.0.0.1")
      val host = InetAddress.getByName("127.45.67.89")
      val service =
        object : VpnService() {
          init {
            attachBaseContext(context)
          }

          override fun protect(socket: Int) = true
        }
      for (controller in ProxyCore.CongestionController.entries) {
        val proxy = ServerSocket(0, 1, host).use { InetSocketAddress(host, it.localPort) }
        val port = ServerSocket(0, 1, loopback).use { it.localPort }
        val (device, peer) = ParcelFileDescriptor.createSocketPair()
        peer.use {
          device.use {
            val spec =
              ProxyCore.Tun(
                service,
                1500,
                listOf("172.19.0.1/30"),
                listOf("172.19.0.2"),
                controller,
                proxy,
              ) {
                device
              }
            ConcordClient().use { client ->
              ConcordVpn(spec, client.init(context)).use { tun ->
                val runtime = ConcordRuntime(client, tun)
                runtime.run {
                  suspend fun load() =
                    runtime.load(
                      dir,
                      ConfigurationOverride(
                        httpPort = port,
                        authentication = listOf("test:password"),
                      ),
                      ConfigurationOverride(),
                      emptyMap(),
                    )
                  ServerSocket(proxy.port, 1, host).use {
                    val failed = runCatching { load() }.exceptionOrNull()
                    assertThat(failed?.message, "port conflict")
                      .isNotNull()
                      .contains("System HTTP proxy failed")
                    assertThat(runtime.activeProfile).isNull()
                  }
                  repeat(2) {
                    load()
                    ServerSocket(0, 4, loopback).use { origin ->
                      val socketTimeoutMillis = 3.seconds.inWholeMilliseconds.toInt()
                      origin.soTimeout = socketTimeoutMillis
                      val address = "127.0.0.1:${origin.localPort}"
                      fun status(endpoint: InetSocketAddress) =
                        Socket().use { socket ->
                          socket.connect(endpoint, socketTimeoutMillis)
                          socket.soTimeout = socketTimeoutMillis
                          socket
                            .getOutputStream()
                            .write(
                              "CONNECT $address HTTP/1.1\r\nHost: $address\r\n\r\n"
                                .encodeToByteArray(),
                            )
                          socket.getInputStream().bufferedReader().readLine().split(" ")[1]
                        }
                      val global = status(InetSocketAddress(loopback, port))
                      assertThat(global).isEqualTo("407")
                      val system = status(proxy)
                      assertThat(system).isEqualTo("200")
                      origin.accept().close()
                    }
                  }
                }
              }
            }
          }
        }
        ServerSocket(proxy.port, 1, host).close()
      }
    }
  }

  @Test
  fun quarantinedNodesAndIgnoredOptionsSurviveMultipleParcelSlices() = runBlocking {
    withTimeout(15.seconds) {
      val dir = context.filesDir.resolve("imported/warnings").apply { mkdirs() }
      val file = dir.resolve("config.yaml")
      // Two full 25-warning Binder replies and a partial final reply.
      val nodes = List(53) { "Unsupported-$it" }
      val unsupported = nodes.joinToString("") { "  - {name: $it, type: tabby-unknown}\n" }
      file.writeText(
        TEST_PROFILE.replace("proxies:\n", "proxies:\n$unsupported") +
          "external-ui: ignored\nexternal-controller-tls: 127.0.0.1:8888\ngeodata-mode: true\n",
      )
      ConcordClient().use { client ->
        client.init(context)
        val runtime = ConcordRuntime(client, null)
        runtime.run {
          val empty = ConfigurationOverride()
          runtime.load(dir, empty, empty, emptyMap())
          val state = runtime.configuration()
          val quarantined = state.warnings.filter { it.quarantined }
          assertThat(quarantined.map { it.subject?.name }.toSet()).isEqualTo(nodes.toSet())
          assertThat(state.ignoredSettings)
            .containsAtLeast("external-ui", "external-controller-tls", "geodata-mode")
          val parcel = Parcel.obtain()
          try {
            state.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            assertThat(parcelableCreator<UiConfiguration>().createFromParcel(parcel))
              .isEqualTo(state)
          } finally {
            parcel.recycle()
          }
          file.writeText(TEST_PROFILE)
          runtime.load(dir, empty, empty, emptyMap())
          assertThat(runtime.configuration().hasWarnings).isFalse()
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
          val spec =
            ProxyCore.Tun(vpn, 1500, listOf("172.19.0.1/30"), listOf("172.19.0.2")) { device }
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
        if (disconnect) assertThat(failure).isNotNull().isInstanceOf<IOException>()
        else if (failure != null) throw failure
      }
      val poll =
        StructPollfd().apply {
          fd = peer.fileDescriptor
          events = OsConstants.POLLIN.toShort()
        }
      assertThat(Os.poll(arrayOf(poll), 2.seconds.inWholeMilliseconds.toInt())).isEqualTo(1)
      assertThat(poll.revents.toInt() and OsConstants.POLLHUP, "TUN descriptor hangup")
        .isNotEqualTo(0)
    }
  }
}
