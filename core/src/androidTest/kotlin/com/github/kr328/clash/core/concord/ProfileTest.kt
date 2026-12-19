package com.github.kr328.clash.core.concord

import androidx.test.platform.app.InstrumentationRegistry
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.TunnelState
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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
  private val context = InstrumentationRegistry.getInstrumentation().targetContext
  private val dir = context.filesDir.resolve("imported/test").apply { mkdirs() }

  @Test
  fun commonProtocolsAndGroupStrategiesSurviveProfileCommit() = runBlocking {
    withTimeout(30000) {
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
          check(warnings.none { it.quarantined }) { warnings }
          for (group in groups) {
            val info = runtime.proxies.group("group-$group", ProxySort.Default)
            check(info.proxies.map { it.name } == nodes.keys.toList()) { info }
            if (group == "select") check(info.now == "VLESS") { info }
          }
          check(runtime.proxies.names(TunnelState.Mode.Rule, true) == listOf("group-select"))
        }
      }
    }
  }

  @Test
  fun restartAndRejectInvalidReload() = runBlocking {
    withTimeout(30000) {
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
            check(engine.proxies.names(engine.mode, true) == listOf("Pick"))
            check(engine.proxies.group("Pick", ProxySort.Default).now == "REJECT")
            check(engine.request { it.select(dir.name, "Pick", "Local") })
            check(engine.proxies.group("Pick", ProxySort.Default).now == "Local")
            engine.proxies.test("Pick", "Local")
            engine.proxies.test("Pick")
            engine.patchMode(TunnelState.Mode.Global)
            // A superseded Binder call can reach the mutex after a newer mode has committed.
            engine.patchMode(TunnelState.Mode.Direct) { false }
            check(engine.proxies.names(engine.mode, false).first() == "GLOBAL")
            file.writeText(TEST_PROFILE.replace("MATCH,Pick", "MATCH,Missing"))
            check(runCatching { engine.load(dir, persistent, session, emptyMap()) }.isFailure)
            check(engine.activeProfile == dir.name)
            val state = client.call("config.general").jsonObject
            check(!state.flag("fellBack") && state.text("mode") == "global")
            check(state.number("mixedPort") == port.toLong())
            file.writeText(TEST_PROFILE)
            engine.load(dir, persistent, session, emptyMap())
          }
          check(client.call("config.general").jsonObject.number("mixedPort") == 0L)
          ServerSocket(port).close()
          ServerSocket(controller).close()
        }
      }
    }
  }

  private inline fun ServerSocket.checkTunnel(mixedPort: Int, verify: (Socket) -> Unit = {}) {
    val address = "127.0.0.1:$localPort"
    Socket(inetAddress, mixedPort).use { tunnel ->
      tunnel.soTimeout = 5000
      tunnel
        .getOutputStream()
        .write("CONNECT $address HTTP/1.1\r\nHost: $address\r\n\r\n".encodeToByteArray())
      val response = tunnel.getInputStream().bufferedReader()
      check(response.readLine().contains("200"))
      while (!response.readLine().isNullOrEmpty()) {}
      tunnel.getOutputStream().write(42)
      accept().use { target ->
        target.soTimeout = 5000
        check(target.getInputStream().read() == 42)
        target.getOutputStream().write(43)
        check(response.read() == 43)
        verify(target)
      }
    }
  }

  @Test
  fun savedNestedSelectionForwardsThroughVMess() = runBlocking {
    withTimeout(20000) {
      val loopback = InetAddress.getByName("127.0.0.1")
      val uuid = "00000000-0000-4000-8000-000000000001"
      ServerSocket(0, 1, loopback).use { origin ->
        origin.soTimeout = 5000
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
            origin.checkTunnel(mixed)
          }
        }
      }
    }
  }

  @Test
  fun measureAndSwitchLiveConnection() = runBlocking {
    withTimeout(20000) {
      val loopback = InetAddress.getByName("127.0.0.1")
      val port = ServerSocket(0).use { it.localPort }
      ServerSocket(0, 4, loopback).use { origin ->
        origin.soTimeout = 5000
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
            val http =
              launch(Dispatchers.IO) {
                repeat(2) {
                  origin.accept().use { socket ->
                    socket.soTimeout = 5000
                    val reader = socket.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) {}
                    delay(15)
                    socket
                      .getOutputStream()
                      .write(
                        "HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".encodeToByteArray(),
                      )
                  }
                }
              }
            for (proxy in listOf("DIRECT", null)) {
              runtime.proxies.test("Pick", proxy)
              val first = runtime.proxies.group("Pick", ProxySort.Delay).proxies.first()
              check(first.name == "DIRECT" && first.delay in 1..5000) { first }
            }
            http.join()
            // A second client may validate a subscription while the service is running.
            ConcordClient().use {
              it.init(context)
              it.prepareProfile(dir, blank, blank, emptyMap())
            }
            origin.checkTunnel(port) { target ->
              check(runtime.select(dir.name, "Pick", "REJECT"))
              check(target.getInputStream().read() == -1)
            }
          }
        }
      }
    }
  }

  @Test
  fun rejectedCommitStopsForwardingUntilRecovery() = runBlocking {
    withTimeout(30000) {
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
              val path = checkNotNull(request.obj("params").obj("profile").text("path"))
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
          check(error is RpcException && error.data?.jsonObject?.flag("fellBack") == true) {
            "Expected a rejected apply, got $error"
          }
          check(engine.activeProfile == null)
          ServerSocket(port).close()
          check(!client.call("config.general").jsonObject.flag("fellBack"))
          load()
          check(engine.activeProfile == dir.name)
        }
      }
    }
  }
}
