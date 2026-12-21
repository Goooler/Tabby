package com.github.kr328.clash.core.concord

import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isBetween
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.TunnelState
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Test

internal const val TEST_PROFILE =
  """
proxies:
  - { name: Local, type: socks5, server: 127.0.0.1, port: 1 }
proxy-groups:
  - { name: Pick, type: select, proxies: [Local, REJECT], url: "http://127.0.0.1:1/" }
rules:
  - MATCH,Pick
"""

class ProfileTest {
  private val socketTimeoutMillis = 5.seconds.inWholeMilliseconds.toInt()
  private val context = InstrumentationRegistry.getInstrumentation().targetContext
  private val dir = context.filesDir.resolve("imported/test").apply { mkdirs() }

  @Test
  fun overlappingProfilePreparationsCleanUpOnlyTheirOwnFiles() = runBlocking {
    withTimeout(15.seconds) {
      dir.resolve("config.yaml").writeText(TEST_PROFILE)
      val blank = ConfigurationOverride()
      val snapshots = context.filesDir.resolve("profile-snapshots")
      fun inputs(params: JsonObject): List<File> {
        val recipe = File(checkNotNull(params.obj("source").obj("whole").text("path")))
        val source =
          Json.parseToJsonElement(recipe.readText()).jsonObject.obj("compose").obj("source")
        return listOf(recipe, File(checkNotNull(source.text("path"))))
      }
      ConcordClient().use { client ->
        client.init(context)
        var outer = emptyList<File>()
        client.prepareProfile(dir, blank, blank, emptyMap()) { params, _ ->
          outer = inputs(params)
          assertThat(outer.all { it.parentFile == snapshots && it.isFile }).isTrue()
          ConcordClient().use { second ->
            second.init(context)
            var inner = emptyList<File>()
            val failure = runCatching {
              second.prepareProfile(dir, blank, blank, emptyMap()) { nested, _ ->
                inner = inputs(nested)
                error("interrupted apply")
              }
            }
            assertThat(failure.exceptionOrNull()?.message).isEqualTo("interrupted apply")
            assertThat(inner.none { it.exists() }).isTrue()
          }
          assertThat(outer.all { it.isFile }).isTrue()
        }
        assertThat(outer.none { it.exists() }).isTrue()
      }
    }
  }

  @Test
  fun clearingAndroidDnsDoesNotQueryThePreviousOrDefaultServer() = runBlocking {
    withTimeout(15.seconds) {
      val loopback = InetAddress.getByName("127.0.0.1")
      DatagramSocket(0, loopback).use { resolver ->
        DatagramSocket(0, loopback).use { fallback ->
          val dns =
            """
            dns:
              enable: true
              enhanced-mode: redir-host
              nameserver: ['system://']
              default-nameserver: ['127.0.0.1:${fallback.localPort}']
          """
              .trimIndent()
          dir.resolve("config.yaml").writeText(TEST_PROFILE + dns)
          ConcordClient().use { client ->
            client.init(context)
            val runtime = ConcordRuntime(client, null)
            val blank = ConfigurationOverride()
            suspend fun query(name: String) =
              client.call("dns.query", buildJsonObject { put("name", name) }).jsonObject
            runtime.run {
              runtime.load(dir, blank, blank, emptyMap())
              runtime.updateNetwork(listOf("127.0.0.1:${resolver.localPort}"), true)
              val answer =
                launch(Dispatchers.IO) {
                  resolver.soTimeout = socketTimeoutMillis
                  val packet = DatagramPacket(ByteArray(512), 512)
                  resolver.receive(packet)
                  // Retain the ID and question, discard EDNS and return one A record.
                  val questionEnd =
                    (12 until packet.length).first { packet.data[it] == 0.toByte() } + 5
                  // Compressed name, type A, class IN, TTL 60, address 192.0.2.1.
                  val response =
                    packet.data.copyOf(questionEnd) +
                      "c00c000100010000003c0004c0000201".hexToByteArray()
                  response[2] = 0x81.toByte()
                  response[3] = 0x80.toByte()
                  response[7] = 1
                  response[11] = 0
                  resolver.send(DatagramPacket(response, response.size, packet.socketAddress))
                }
              val result = query("before.example")
              answer.join()
              assertThat(result.array("answers").single().jsonObject.text("data"))
                .isEqualTo("192.0.2.1")
              runtime.updateNetwork(emptyList(), false)
              assertThat(runCatching { query("after.example") })
                .isFailure()
                .isInstanceOf<RpcException>()
              for (socket in listOf(resolver, fallback)) {
                socket.soTimeout = 200.milliseconds.inWholeMilliseconds.toInt()
                assertThat(runCatching { socket.receive(DatagramPacket(ByteArray(512), 512)) })
                  .isFailure()
                  .isInstanceOf<SocketTimeoutException>()
              }
            }
          }
        }
      }
    }
  }

  @Test
  fun commonProtocolsAndGroupStrategiesSurviveProfileCommit() = runBlocking {
    withTimeout(30.seconds) {
      val uuid = "00000000-0000-4000-8000-000000000001"
      val nodes =
        linkedMapOf(
          "AnyTLS" to "anytls, password: test, sni: example.org",
          "SS" to "ss, cipher: aes-128-gcm, password: test",
          "Trojan" to "trojan, password: test",
          "VMess" to "vmess, uuid: $uuid, alterId: 0, cipher: auto",
          "VLESS" to "vless, uuid: $uuid",
          "Hysteria2" to "hysteria2, password: test",
          "TUIC" to "tuic, uuid: $uuid, password: test",
        )
      val groups = listOf("select", "fallback", "url-test", "load-balance")
      dir
        .resolve("config.yaml")
        .writeText(
          buildString {
            appendLine("proxies:")
            nodes.forEach { (name, spec) ->
              appendLine("  - {name: $name, server: 127.0.0.1, port: 1, type: $spec}")
            }
            appendLine("proxy-groups:")
            groups.forEach { group ->
              appendLine(
                "  - {name: group-$group, type: $group, proxies: ${nodes.keys.toList()}, url: 'http://127.0.0.1:1/', interval: 3600}",
              )
            }
            appendLine("dns: {enable: true, enhanced-mode: fake-ip, nameserver: [127.0.0.1]}")
            appendLine("rules: ['MATCH,group-select']")
          },
        )
      ConcordClient().use { client ->
        client.init(context)
        val runtime = ConcordRuntime(client, null)
        val blank = ConfigurationOverride()
        runtime.run {
          runtime.load(dir, blank, blank, mapOf("group-select" to "VLESS"))
          val warnings = runtime.configuration().warnings
          assertThat(warnings.filter { it.quarantined }).isEmpty()
          for (group in groups) {
            val info = runtime.proxies.group("group-$group", ProxySort.Default)
            assertThat(info.proxies.map { it.name }).isEqualTo(nodes.keys.toList())
            if (group == "select") assertThat(info.now).isEqualTo("VLESS")
          }
          assertThat(runtime.proxies.names(TunnelState.Mode.Rule, true))
            .containsExactly("group-select")
        }
      }
    }
  }

  @Test
  fun restartAndRejectInvalidReload() = runBlocking {
    withTimeout(30.seconds) {
      val port = ServerSocket(0).use { it.localPort }
      val file = dir.resolve("config.yaml")
      repeat(2) {
        file.writeText(TEST_PROFILE)
        ConcordClient().use { client ->
          client.init(context)
          val engine = ConcordRuntime(client, null)
          val controller = ServerSocket(0).use { it.localPort }
          val persistent =
            ConfigurationOverride(
              mixedPort = port,
              externalController = "127.0.0.1:$controller",
              secret = "test",
            )
          val session = ConfigurationOverride()
          engine.run {
            engine.load(dir, persistent, session, mapOf("Pick" to "REJECT"))
            Socket("127.0.0.1", controller).close()
            assertThat(engine.proxies.names(engine.mode, true)).containsExactly("Pick")
            assertThat(engine.proxies.group("Pick", ProxySort.Default).now).isEqualTo("REJECT")
            assertThat(engine.request { it.select(dir.name, "Pick", "Local") }).isTrue()
            assertThat(engine.proxies.group("Pick", ProxySort.Default).now).isEqualTo("Local")
            engine.proxies.test("Pick", "Local")
            engine.proxies.test("Pick")
            engine.patchMode(TunnelState.Mode.Global)
            // A superseded Binder call can reach the mutex after a newer mode has committed.
            engine.patchMode(TunnelState.Mode.Direct) { false }
            assertThat(engine.proxies.names(engine.mode, false).first()).isEqualTo("GLOBAL")
            file.writeText(TEST_PROFILE.replace("MATCH,Pick", "MATCH,Missing"))
            assertThat(runCatching { engine.load(dir, persistent, session, emptyMap()) })
              .isFailure()
            assertThat(engine.activeProfile).isEqualTo(dir.name)
            val state = client.call("config.general").jsonObject
            assertThat(state.flag("fellBack")).isFalse()
            assertThat(state.text("mode")).isEqualTo("global")
            assertThat(state.number("mixedPort")).isEqualTo(port.toLong())
            file.writeText(TEST_PROFILE)
            engine.load(dir, persistent, session, emptyMap())
          }
          assertThat(client.call("config.general").jsonObject.number("mixedPort")).isEqualTo(0L)
          ServerSocket(port).close()
          ServerSocket(controller).close()
        }
      }
    }
  }

  private inline fun ServerSocket.checkTunnel(
    mixedPort: Int,
    verify: (Socket, Socket) -> Unit = { _, _ -> },
  ) {
    val address = "127.0.0.1:$localPort"
    Socket(inetAddress, mixedPort).use { tunnel ->
      tunnel.soTimeout = socketTimeoutMillis
      tunnel
        .getOutputStream()
        .write("CONNECT $address HTTP/1.1\r\nHost: $address\r\n\r\n".encodeToByteArray())
      val response = tunnel.getInputStream().bufferedReader()
      assertThat(response.readLine()).contains("200")
      while (!response.readLine().isNullOrEmpty()) {}
      tunnel.getOutputStream().write(42)
      accept().use { target ->
        target.soTimeout = socketTimeoutMillis
        assertThat(target.getInputStream().read()).isEqualTo(42)
        target.getOutputStream().write(43)
        assertThat(response.read()).isEqualTo(43)
        verify(target, tunnel)
      }
    }
  }

  @Test
  fun savedNestedSelectionKeepsVMessStreamAcrossMemoryRelease() = runBlocking {
    withTimeout(20.seconds) {
      val loopback = InetAddress.getByName("127.0.0.1")
      val uuid = "00000000-0000-4000-8000-000000000001"
      ServerSocket(0, 1, loopback).use { origin ->
        origin.soTimeout = socketTimeoutMillis
        val (mixed, inbound) =
          ServerSocket(0, 1, loopback).use { first ->
            ServerSocket(0, 1, loopback).use { second -> first.localPort to second.localPort }
          }
        dir
          .resolve("config.yaml")
          .writeText(
            """
              listeners:
                - {name: relay, type: vmess, listen: 127.0.0.1, port: $inbound, users: [{uuid: $uuid, alterId: 0}]}
              proxies:
                - {name: Node, type: vmess, server: 127.0.0.1, port: $inbound, uuid: $uuid, alterId: 0, cipher: auto}
              proxy-groups:
                - {name: Outer, type: select, proxies: [REJECT, Inner]}
                - {name: Inner, type: select, proxies: [REJECT, Node]}
              rules:
                - IN-NAME,relay,DIRECT
                - MATCH,Outer
              """
              .trimIndent(),
          )
        ConcordClient().use { client ->
          client.init(context)
          val runtime = ConcordRuntime(client, null)
          runtime.run {
            runtime.load(
              dir,
              ConfigurationOverride(mixedPort = mixed),
              ConfigurationOverride(),
              mapOf("Outer" to "Inner", "Inner" to "Node"),
            )
            origin.checkTunnel(mixed) { target, tunnel ->
              client.call("core.releaseMemory")
              tunnel.getOutputStream().write(44)
              assertThat(target.getInputStream().read()).isEqualTo(44)
              target.getOutputStream().write(45)
              assertThat(tunnel.getInputStream().read()).isEqualTo(45)
            }
          }
        }
      }
    }
  }

  @Test
  fun measureAndSwitchLiveConnection() = runBlocking {
    withTimeout(20.seconds) {
      val loopback = InetAddress.getByName("127.0.0.1")
      val port = ServerSocket(0).use { it.localPort }
      ServerSocket(0, 4, loopback).use { origin ->
        origin.soTimeout = socketTimeoutMillis
        val address = "127.0.0.1:${origin.localPort}"
        dir
          .resolve("config.yaml")
          .writeText(
            TEST_PROFILE.replace("[Local, REJECT]", "[DIRECT, REJECT]")
              .replace("http://127.0.0.1:1/", "http://$address/"),
          )
        ConcordClient().use { client ->
          client.init(context)
          val runtime = ConcordRuntime(client, null)
          val blank = ConfigurationOverride()
          runtime.run {
            runtime.load(dir, ConfigurationOverride(mixedPort = port), blank, emptyMap())
            fun readRequest(): Socket =
              origin.accept().apply {
                soTimeout = socketTimeoutMillis
                val reader = getInputStream().bufferedReader()
                while (!reader.readLine().isNullOrEmpty()) {}
              }
            fun Socket.respond() {
              getOutputStream()
                .write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".encodeToByteArray())
            }
            fun group() = runtime.proxies.group("Pick", ProxySort.Default)
            suspend fun measure(proxy: String?) {
              val request = launch(Dispatchers.IO) { runtime.proxies.test("Pick", proxy) }
              readRequest().use {
                delay(15.milliseconds)
                it.respond()
              }
              request.join()
              val first = runtime.proxies.group("Pick", ProxySort.Delay).proxies.first()
              assertThat(first.name).isEqualTo("DIRECT")
              assertThat(first.delay.milliseconds).isBetween(1.milliseconds, 5.seconds)
            }
            measure("DIRECT")
            val initial = group()
            runtime.updateNetwork(emptyList(), false)
            assertThat(group()).isEqualTo(initial)

            // Hold a single probe across the reset until the new batch has completed.
            val old = launch(Dispatchers.IO) { runtime.proxies.test("Pick", "DIRECT") }
            readRequest().use { outstanding ->
              runtime.updateNetwork(emptyList(), true)
              assertThat(group().proxies.first().delay).isEqualTo(Int.MAX_VALUE)
              measure(null)
              val current = group()
              outstanding.respond()
              old.join()
              assertThat(group()).isEqualTo(current)
            }
            // A second client may validate a subscription while the service is running.
            ConcordClient().use {
              it.init(context)
              it.prepareProfile(dir, blank, blank, emptyMap())
            }
            origin.checkTunnel(port) { target, _ ->
              assertThat(runtime.select(dir.name, "Pick", "REJECT")).isTrue()
              assertThat(target.getInputStream().read()).isEqualTo(-1)
            }
          }
        }
      }
    }
  }

  @Test
  fun nativeFallbackClosesExistingConnectionsAndRefusesNewOnes() = runBlocking {
    withTimeout(20.seconds) {
      val loopback = InetAddress.getByName("127.0.0.1")
      ServerSocket(0, 1, loopback).use { origin ->
        origin.soTimeout = socketTimeoutMillis
        val port = ServerSocket(0, 1, loopback).use { it.localPort }
        val blank = ConfigurationOverride()
        val file = dir.resolve("config.yaml")
        file.writeText(TEST_PROFILE.replace("MATCH,Pick", "MATCH,DIRECT"))
        ConcordClient().use { client ->
          client.init(context)
          val runtime = ConcordRuntime(client, null)
          runtime.run {
            runtime.load(dir, ConfigurationOverride(mixedPort = port), blank, emptyMap())
            origin.checkTunnel(port) { target, _ ->
              // Bypass Tabby's preflight and pause to exercise the native fallback itself.
              file.writeText("rules: ['NOT-A-RULE,x,DIRECT']")
              val params = wholeProfile(file, buildJsonObject {})
              val error = runCatching { client.call("config.apply", params) }.exceptionOrNull()
              assertThat(error).isNotNull().isInstanceOf<RpcException>().given {
                assertThat(it.data?.jsonObject?.flag("fellBack")).isEqualTo(true)
              }
              assertThat(target.getInputStream().read()).isEqualTo(-1)
            }
            client.call(
              "config.patch",
              buildJsonObject {
                put("mixedPort", port)
                put("mode", "direct")
              },
            )
            client.call("engine.start")
            assertThat(client.call("config.general").jsonObject.flag("fellBack")).isTrue()
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(loopback, port))
            Socket(proxy).use { socket ->
              // A listener can acknowledge CONNECT before reading the first byte.
              socket.soTimeout = socketTimeoutMillis
              try {
                socket.connect(origin.localSocketAddress, socketTimeoutMillis)
                socket.getOutputStream().write(42)
                assertThat(socket.getInputStream().read()).isEqualTo(-1)
              } catch (_: SocketException) {
                // Refusal during the handshake or a connection reset also ends the stream.
              }
            }
            origin.soTimeout = 300.milliseconds.inWholeMilliseconds.toInt()
            assertThat(runCatching { origin.accept().close() })
              .isFailure()
              .isInstanceOf<SocketTimeoutException>()
            file.writeText(TEST_PROFILE.replace("MATCH,Pick", "MATCH,DIRECT"))
            runtime.load(dir, ConfigurationOverride(mixedPort = port), blank, emptyMap())
            origin.soTimeout = socketTimeoutMillis
            origin.checkTunnel(port)
          }
        }
      }
    }
  }

  @Test
  fun rejectedCommitStopsForwardingUntilRecovery() = runBlocking {
    withTimeout(30.seconds) {
      dir.resolve("config.yaml").writeText(TEST_PROFILE)
      val port = ServerSocket(0).use { it.localPort }
      val native = NativeTransport()
      val fault =
        object : ConcordTransport by native {
          var reject = false

          override fun send(message: ByteArray): Boolean {
            val request = Json.parseToJsonElement(message.decodeToString()).jsonObject
            if (reject && request.text("method") == "config.apply") {
              reject = false
              // Simulate an input failure after config.validate, at the native commit boundary.
              val path = checkNotNull(request.obj("params").obj("source").obj("whole").text("path"))
              File(path).writeText("rules: ['NOT-A-RULE,x,DIRECT']")
            }
            return native.send(message)
          }
        }
      ConcordClient(fault).use { client ->
        client.init(context)
        val engine = ConcordRuntime(client, null)
        suspend fun load() =
          engine.load(
            dir,
            ConfigurationOverride(mixedPort = port),
            ConfigurationOverride(),
            emptyMap(),
          )
        engine.run {
          load()
          fault.reject = true
          val error = runCatching { load() }.exceptionOrNull()
          assertThat(error).isNotNull().isInstanceOf<RpcException>().given { rpc ->
            assertThat(rpc.data?.jsonObject?.flag("fellBack")).isEqualTo(true)
          }
          assertThat(engine.activeProfile).isNull()
          ServerSocket(port).close()
          assertThat(client.call("config.general").jsonObject.flag("fellBack")).isFalse()
          load()
          assertThat(engine.activeProfile).isEqualTo(dir.name)
        }
      }
    }
  }
}
