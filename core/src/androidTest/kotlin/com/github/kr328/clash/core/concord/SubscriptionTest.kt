package com.github.kr328.clash.core.concord

import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.FetchStatus
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.ProxySort
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

class SubscriptionTest {
  @Test
  fun contentImportAndRefresh() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val dir = context.filesDir.resolve("imported/content")
    dir.deleteRecursively()
    val source = context.cacheDir.resolve("profiles").apply { mkdirs() }.resolve("test.yaml")
    val url =
      FileProvider.getUriForFile(context, context.packageName + ".profiles", source).toString()
    val subscription = Subscription(context) {}
    source.writeText(TEST_PROFILE)
    subscription.fetch(dir, url, false)
    val file = dir.resolve("config.yaml")
    source.writeText(TEST_PROFILE.replace("Local", "Updated"))
    subscription.fetch(dir, url, false)
    check(file.readText() == TEST_PROFILE)
    subscription.fetch(dir, url, true)
    check(file.readText() == source.readText())
    source.writeText("")
    check(runCatching { subscription.fetch(dir, url, true) }.isFailure)
    check(file.length() > 0)
  }

  @Test
  fun providerStartupKeepsListenersClosedUntilReady() = runBlocking {
    withTimeout(15000) {
      val context = InstrumentationRegistry.getInstrumentation().targetContext
      val dir = context.filesDir.resolve("imported/pending")
      dir.deleteRecursively()
      dir.mkdirs()
      val port = ServerSocket(0).use { it.localPort }
      ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
        server.soTimeout = 5000
        dir
          .resolve("config.yaml")
          .writeText(
            """
          proxy-providers:
            Nodes: {type: http, url: "http://127.0.0.1:${server.localPort}/nodes"}
          proxy-groups:
            - {name: Pick, type: select, use: [Nodes]}
          rules:
            - IP-CIDR,127.0.0.0/8,DIRECT
            - MATCH,Pick
          """
              .trimIndent(),
          )
        ConcordClient().use { client ->
          client.init(context)
          val runtime = ConcordRuntime(client, null)
          runtime.run {
            for (fail in listOf(true, false)) {
              val requested = CompletableDeferred<Unit>()
              val respond = CompletableDeferred<Unit>()
              val fixture =
                launch(Dispatchers.IO) {
                  server.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    while (!input.readLine().isNullOrEmpty()) {}
                    requested.complete(Unit)
                    respond.await()
                    val status = if (fail) "500 Error" else "200 OK"
                    val body = "proxies: [{name: Ready, type: socks5, server: 127.0.0.1, port: 1}]"
                    socket
                      .getOutputStream()
                      .write(
                        "HTTP/1.1 $status\r\nConnection: close\r\nContent-Length: ${body.length}\r\n\r\n$body"
                          .encodeToByteArray(),
                      )
                  }
                }
              val loading = async {
                runCatching {
                  runtime.load(
                    dir,
                    ConfigurationOverride(mixedPort = port),
                    ConfigurationOverride(),
                    emptyMap(),
                  )
                }
              }
              requested.await()
              check(!loading.isCompleted && runtime.activeProfile == null)
              ServerSocket(port).close()
              respond.complete(Unit)
              fixture.join()
              val result = loading.await()
              if (fail) {
                check(result.exceptionOrNull()?.message == "Concord could not load a provider") {
                  result
                }
                check(runtime.activeProfile == null)
                ServerSocket(port).close()
              } else {
                result.getOrThrow()
                check(
                  runtime.proxies.group("Pick", ProxySort.Default).proxies.single().name == "Ready",
                )
                Socket("127.0.0.1", port).close()
              }
            }
          }
        }
      }
    }
  }

  @Test
  fun inlineProxyAndBinaryRuleProviderLoadTogether() = runBlocking {
    withTimeout(15000) {
      val context = InstrumentationRegistry.getInstrumentation().targetContext
      val dir = context.filesDir.resolve("imported/inline")
      val providers = dir.resolve("providers").apply { mkdirs() }
      // Zstd-compressed MRS v1 IP-CIDR set containing just 198.51.100.8/32.
      providers
        .resolve("test.mrs")
        .writeBytes(
          android.util.Base64.decode(
            "KLUv/QRYLQEAuE1SUwEBAAAAAP//xjNkCAAA///GM2QIBQBEkQMEWAqsEDCAIiVKKoc=",
            0,
          ),
        )
      dir
        .resolve("config.yaml")
        .writeText(
          """
          proxy-providers:
            Local:
              type: inline
              payload:
                - {name: Loop, type: socks5, server: 127.0.0.1, port: 1}
          rule-providers:
            Blocked: {type: file, behavior: ipcidr, format: mrs, path: ./test.mrs}
          proxy-groups:
            - {name: Pick, type: select, use: [Local]}
          rules:
            - RULE-SET,Blocked,REJECT,no-resolve
            - MATCH,Pick
          """
            .trimIndent(),
        )
      ConcordClient().use { client ->
        client.init(context)
        val runtime = ConcordRuntime(client, null)
        val blank = ConfigurationOverride()
        runtime.run {
          runtime.load(dir, blank, blank, emptyMap())
          check(client.providers().single { it.name == "Blocked" }.updatedAt > 0)
          check(runtime.proxies.group("Pick", ProxySort.Default).proxies.single().name == "Loop")
        }
      }
    }
  }

  @Test
  fun offlineUpgradeReusesImplicitMihomoCaches() = runBlocking {
    withTimeout(15000) {
      val context = InstrumentationRegistry.getInstrumentation().targetContext
      val dir = context.filesDir.resolve("imported/upgrade")
      dir.deleteRecursively()
      val cache = dir.resolve("providers")
      cache.resolve("proxies").mkdirs()
      cache.resolve("rules").mkdirs()
      cache
        .resolve("proxies/34e317dabd33d8ad4fd229180ce9f885")
        .writeText("proxies: [{name: Saved, type: socks5, server: 127.0.0.1, port: 1}]")
      cache.resolve("rules/74e8df339b841a5772e636ce8487bd4f").writeText("payload: ['example.org']")
      dir
        .resolve("config.yaml")
        .writeText(
          """
          proxy-providers:
            Nodes: {type: http, url: http://127.0.0.1:18090/nodes, interval: 86400}
          rule-providers:
            Sites: {type: http, behavior: domain, url: http://127.0.0.1:18090/rules, interval: 86400}
          proxy-groups:
            - {name: Pick, type: select, proxies: [REJECT], use: [Nodes]}
          rules:
            - RULE-SET,Sites,REJECT
            - MATCH,Pick
          """
            .trimIndent(),
        )
      ConcordClient().use { client ->
        client.init(context)
        val blank = ConfigurationOverride()
        val runtime = ConcordRuntime(client, null)
        runtime.run {
          runtime.load(dir, blank, blank, mapOf("Pick" to "Saved"))
          val providers = client.providers()
          check(providers.map { it.name }.toSet() == setOf("Nodes", "Sites"))
          check(providers.all { it.updatedAt > 0 })
          check(runtime.proxies.group("Pick", ProxySort.Default).now == "Saved")
        }
      }
    }
  }

  @Test
  fun missingRuleProviderBlocksUntilRepaired() = runBlocking {
    withTimeout(15000) {
      val context = InstrumentationRegistry.getInstrumentation().targetContext
      val dir = context.filesDir.resolve("imported/rule")
      dir.deleteRecursively()
      val providers = dir.resolve("providers").apply { mkdirs() }
      dir
        .resolve("config.yaml")
        .writeText(
          TEST_PROFILE.replace(
            "rules:",
            """
            rule-providers:
              Sites: {type: file, behavior: domain, path: ./sites.yaml}
            rules:
              - RULE-SET,Sites,REJECT
            """
              .trimIndent(),
          ),
        )
      ConcordClient().use { client ->
        client.init(context)
        val runtime = ConcordRuntime(client, null)
        val blank = ConfigurationOverride()
        runtime.run {
          val failed = runCatching { runtime.load(dir, blank, blank, emptyMap()) }
          check(failed.isFailure && runtime.activeProfile == null)
          providers.resolve("sites.yaml").writeText("payload: ['example.org']\n")
          runtime.load(dir, blank, blank, emptyMap())
          val rules = client.providers().single { it.type == Provider.Type.Rule }
          check(rules.name == "Sites" && rules.updatedAt > 0)
        }
      }
    }
  }

  @Test
  fun redirectedProviderPreservesHeadersAndStreamsGzip() = runBlocking {
    withTimeout(15000) {
      val context = InstrumentationRegistry.getInstrumentation().targetContext
      val file = context.cacheDir.resolve("gzip-provider.yaml")
      file.delete()
      val content = "payload:\n" + "  - example.org\n".repeat(8192)
      val compressed = ByteArrayOutputStream()
      GZIPOutputStream(compressed).use { it.write(content.encodeToByteArray()) }
      ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
        server.soTimeout = 5000
        val fixture =
          launch(Dispatchers.IO) {
            for (path in listOf("/start", "/nodes")) {
              server.accept().use { socket ->
                socket.soTimeout = 5000
                val input = socket.getInputStream().bufferedReader()
                check(input.readLine().startsWith("GET $path "))
                val headers = generateSequence {
                  input.readLine()
                }
                  .takeWhile { it.isNotEmpty() }
                  .toList()
                check(
                  headers.single { it.startsWith("User-Agent:", true) }.endsWith("custom-agent"),
                )
                check(headers.any { it.equals("X-Test: provider", true) })
                val out = socket.getOutputStream()
                if (path == "/start") {
                  out.write(
                    "HTTP/1.1 302 Found\r\nLocation: /nodes\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                      .encodeToByteArray(),
                  )
                } else {
                  out.write(
                    "HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: ${compressed.size()}\r\nConnection: close\r\n\r\n"
                      .encodeToByteArray(),
                  )
                  compressed.writeTo(out)
                }
              }
            }
          }
        val headers = mapOf("user-agent" to listOf("custom-agent"), "X-Test" to listOf("provider"))
        val entry =
          ProviderFile("Nodes", file, "http://127.0.0.1:${server.localPort}/start", headers)
        Subscription(context) {}.providers(listOf(entry))
        fixture.join()
        check(file.readText() == content)
      }
    }
  }

  @Test
  fun failedAndCancelledDownloadsKeepTheLastProfile() = runBlocking {
    withTimeout(15000) {
      val context = InstrumentationRegistry.getInstrumentation().targetContext
      val dir = context.cacheDir.resolve("interrupted").apply { mkdirs() }
      val profile = dir.resolve("config.yaml").apply { writeText(TEST_PROFILE) }
      val subscription = Subscription(context) {}
      ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
        server.soTimeout = 5000
        val url = "http://127.0.0.1:${server.localPort}/profile?token=private"
        for (mode in listOf("error", "empty", "truncated", "cancel")) {
          val sent = CompletableDeferred<Unit>()
          val close = CompletableDeferred<Unit>()
          val fixture =
            launch(Dispatchers.IO) {
              server.accept().use { socket ->
                socket.soTimeout = 5000
                val input = socket.getInputStream().bufferedReader()
                while (!input.readLine().isNullOrEmpty()) {}
                val status = if (mode == "error") "403 Forbidden" else "200 OK"
                val size = if (mode == "empty") 0 else 100
                val out = socket.getOutputStream()
                out.write(
                  "HTTP/1.1 $status\r\nContent-Length: $size\r\nConnection: close\r\n\r\n"
                    .encodeToByteArray(),
                )
                if (size > 0) out.write("partial".encodeToByteArray())
                sent.complete(Unit)
                if (mode == "cancel") close.await()
              }
            }
          if (mode == "cancel") {
            val download = launch { subscription.fetch(dir, url, true) }
            sent.await()
            while (dir.listFiles().orEmpty().none { it.extension == "tmp" && it.length() > 0 }) {
              delay(10)
            }
            download.cancelAndJoin()
            close.complete(Unit)
          } else {
            val error = runCatching { subscription.fetch(dir, url, true) }.exceptionOrNull()
            checkNotNull(error) { mode }
            if (mode == "error") check(error.message == "HTTP 403 from 127.0.0.1") { error }
          }
          fixture.join()
          check(profile.readText() == TEST_PROFILE)
          check(dir.listFiles()?.toList() == listOf(profile))
        }
      }
    }
  }

  @Test
  fun httpAndProviders() = runBlocking {
    withTimeout(20000) {
      val context = InstrumentationRegistry.getInstrumentation().targetContext
      val dir = context.filesDir.resolve("imported/subscription")
      dir.deleteRecursively()
      val status = mutableListOf<FetchStatus>()
      val sub = Subscription(context) { status.add(it) }
      ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
        val origin = "http://127.0.0.1:${server.localPort}"
        val fixture =
          launch(Dispatchers.IO) {
            server.soTimeout = 10000
            repeat(3) { index ->
              server.accept().use { socket ->
                val request = socket.getInputStream().bufferedReader()
                val lines = generateSequence {
                  request.readLine()
                }
                  .takeWhile { it.isNotEmpty() }
                  .toList()
                if (index < 2) check(lines.any { it.startsWith("User-Agent: Tabby/", true) })
                val body =
                  if (index == 0)
                    """
                proxy-providers:
                  Nodes: {type: http, url: "$origin/nodes", path: ./nodes.yaml, interval: 3600}
                proxy-groups:
                  - {name: Pick, type: select, use: [Nodes]}
                rules:
                  - IP-CIDR,127.0.0.0/8,DIRECT
                  - MATCH,Pick
              """
                      .trimIndent()
                  else
                    "proxies:\n  - {name: Loop$index, type: socks5, server: 127.0.0.1, port: 1}\n"
                socket
                  .getOutputStream()
                  .write(
                    ("HTTP/1.1 200 OK\r\nConnection: close\r\n" +
                        "Subscription-Userinfo: upload=5; download=11; total=99; expire=1234\r\n" +
                        "Profile-Update-Interval: 6\r\nContent-Length: ${body.length}\r\n\r\n$body")
                      .encodeToByteArray(),
                  )
              }
            }
          }
        sub.fetch(dir, "$origin/profile", true)
        ConcordClient().use { client ->
          client.init(context)
          val blank = ConfigurationOverride()
          client.prepareProfile(dir, blank, blank, emptyMap(), sub)
          check(dir.resolve("providers/nodes.yaml").isFile)
          val engine = ConcordRuntime(client, null)
          engine.run {
            engine.load(dir, blank, blank, emptyMap())
            val info = client.providers().single { it.name == "Nodes" }
            check(info.type == Provider.Type.Proxy && info.vehicleType == Provider.VehicleType.HTTP)
            fun node() = engine.proxies.group("Pick", ProxySort.Default).proxies.single().name
            check(info.updatedAt > 0)
            check(node() == "Loop1")
            engine.updateProvider(info.type, info.name)
            fixture.join()
            check(node() == "Loop2")
          }
        }
        check(
          status.map { it.action } ==
            listOf(
              FetchStatus.Action.FetchConfiguration,
              FetchStatus.Action.SubscriptionInfo,
              FetchStatus.Action.FetchProviders,
              FetchStatus.Action.Verifying,
            ),
        )
        check(
          status[1].let {
            it.subTotal == 99L &&
              it.subUpload == 5L &&
              it.subDownload == 11L &&
              it.subExpire == 1234000L &&
              it.subUpdateInterval == 21600000L
          },
        )
      }
    }
  }
}
