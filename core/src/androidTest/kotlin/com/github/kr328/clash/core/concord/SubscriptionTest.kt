package com.github.kr328.clash.core.concord

import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.FetchStatus
import com.github.kr328.clash.core.model.Provider
import com.github.kr328.clash.core.model.ProxySort
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

class SubscriptionTest {
  @Test
  fun contentImportAndRefresh() {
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
