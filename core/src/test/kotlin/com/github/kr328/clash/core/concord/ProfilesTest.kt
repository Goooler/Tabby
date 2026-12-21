package com.github.kr328.clash.core.concord

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContainKey
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.TunnelState
import java.io.File
import java.net.InetSocketAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfilesTest {
  @get:Rule val folder = TemporaryFolder()
  private val defaults = ConfigurationOverride()

  @Test
  fun startupCleanupOnlyRemovesGeneratedSnapshots() {
    val home = folder.root
    val snapshots = folder.newFolder("profile-snapshots")
    val imported = folder.newFolder("imported")
    val keep =
      listOf(
        folder.newFile("config.yaml"),
        folder.newFile("profile-work.yaml"),
        folder.newFile("profile-123.txt"),
        folder.newFolder("profile-456.json"),
        imported.resolve("profile-123.yaml").apply { writeText("user profile") },
      )
    val stale =
      listOf(home, snapshots).flatMap { directory ->
        listOf("profile-123.yaml", "profile-123.json").map {
          directory.resolve(it).apply { writeText("temporary") }
        }
      }

    clearStaleProfileSnapshots(home)

    for (file in stale) assertThat(file.exists(), file.name).isFalse()
    for (file in keep) assertThat(file.exists(), file.name).isTrue()
  }

  @Test
  fun systemDnsFollowsTheProfileAndExplicitOverrideWithoutDuplicates() {
    fun servers(enabled: Boolean, append: Boolean? = null, system: Boolean = false): List<String> {
      val base = buildJsonObject {
        putJsonObject("dns") {
          put("enable", enabled)
          val servers = if (system) listOf("1.1.1.1", "system://") else listOf("1.1.1.1")
          put("nameserver", strings(servers))
        }
      }
      val override =
        ConfigurationOverride(app = ConfigurationOverride.App(appendSystemDns = append))
      return androidOverlay(folder.root, base, override, defaults)
        .config
        .obj("dns")
        .array("nameserver")
        .map { it.jsonPrimitive.content }
    }

    assertThat(servers(true)).containsExactly("1.1.1.1")
    assertThat(servers(false)).containsExactly("1.1.1.1", "system://")
    assertThat(servers(false, append = false)).containsExactly("1.1.1.1")
    assertThat(servers(true, append = true, system = true)).containsExactly("1.1.1.1", "system://")
  }

  @Test
  fun overlayRetainsNestedValuesAndRestrictsListeners() {
    val base =
      Json.parseToJsonElement(
          """
      {
        "external-controller": "0.0.0.0:8080", "secret": "subscription",
        "mode": "direct", "mixed-port": 9000,
        "dns": {"enable": true, "nameserver":["1.1.1.1"], "respect-rules":true},
        "tun":{"enable":true,"auto-route":true},
        "listeners":[{"type":"socks","port":7891},{"type":"tun"},{"type":"redir"},{"type":"tproxy"}]
      }
    """,
        )
        .jsonObject
    val persistent =
      ConfigurationOverride(
        mode = TunnelState.Mode.Global,
        mixedPort = 9001,
        dns = ConfigurationOverride.Dns(ipv6 = false),
        app = ConfigurationOverride.App(appendSystemDns = true),
      )
    val session =
      ConfigurationOverride(
        mode = TunnelState.Mode.Rule,
        dns = ConfigurationOverride.Dns(preferH3 = true),
      )
    val overlay = androidOverlay(folder.root, base, persistent, session)
    assertThat(overlay.ignored)
      .containsExactly("listeners[1].type", "listeners[2].type", "listeners[3].type")
    assertThat(overlay.host.text("externalController")).isEqualTo("")
    assertThat(overlay.host.text("secret")).isEqualTo("")
    with(overlay.config) {
      assertThat(this).doesNotContainKey("external-controller")
      assertThat(this).doesNotContainKey("secret")
      assertThat(text("mode")).isEqualTo("rule")
      assertThat(number("mixed-port")).isEqualTo(9001L)
      assertThat(array("listeners").single().jsonObject.number("port")).isEqualTo(7891L)
      assertThat(obj("tun").flag("enable")).isFalse()
      assertThat(obj("tun").flag("auto-route")).isFalse()
      val dns = obj("dns")
      assertThat(dns.flag("respect-rules")).isTrue()
      assertThat(dns.flag("prefer-h3")).isTrue()
      assertThat(dns.text("ipv6")).isEqualTo("false")
      assertThat(dns.array("nameserver")).isEqualTo(strings(listOf("1.1.1.1", "system://")))
    }
  }

  @Test
  fun recipeRemovesHostSettingsAndReplacesFilteredSections() {
    val source = folder.newFile("source.yaml")
    val base =
      Json.parseToJsonElement(
          """
        {
          "external-controller": "0.0.0.0:8080", "secret": "subscription",
          "tun": {"enable": true, "stack": "gvisor"},
          "mixed-port": 7890, "proxies": null, "rule": null
        }
        """,
        )
        .jsonObject
    val overlay = androidOverlay(folder.root, base, defaults, defaults)
    val recipe = overlay.recipe(source, base).obj("compose")
    assertThat(recipe.obj("source").text("path")).isEqualTo(source.absolutePath)
    val edits = recipe.array("patch").map { it.jsonObject }.associateBy { it.text("path") }
    assertThat(edits.getValue("/external-controller").text("op")).isEqualTo("delete")
    assertThat(edits.getValue("/secret").text("op")).isEqualTo("delete")
    val tun = edits.getValue("/tun")
    assertThat(tun.text("op")).isEqualTo("replace")
    assertThat(tun.obj("value")).doesNotContainKey("stack")
    assertThat(tun.obj("value").flag("enable")).isFalse()
    assertThat(edits).doesNotContainKey("/mixed-port")
    assertThat(edits).doesNotContainKey("/proxies")
    assertThat(edits).doesNotContainKey("/rule")
  }

  @Test
  fun systemProxyIsLocalAndDoesNotChangeOtherListeners() {
    val profile =
      Json.parseToJsonElement(
          """{
      "listeners":[{"type":"http","name":"other","port":7890}],
      "authentication":["user:password"],
      "tun":{"stack":"gvisor"},
      "external-ui":"ui",
      "external-controller-tls":"127.0.0.1:9090",
      "geodata-mode":true
    }""",
        )
        .jsonObject
    val regular = androidOverlay(folder.root, profile, defaults, defaults)
    assertThat(regular.config.array("listeners")).hasSize(1)
    assertThat(regular.config.obj("tun")).doesNotContainKey("stack")
    assertThat(regular.config).doesNotContainKey("external-ui")
    assertThat(regular.config).doesNotContainKey("external-controller-tls")
    assertThat(regular.ignored.toSet())
      .isEqualTo(setOf("tun.stack", "external-ui", "external-controller-tls", "geodata-mode"))
    fun withProxy(host: String) =
      androidOverlay(folder.root, profile, defaults, defaults, InetSocketAddress(host, 9000))
    assertThat(runCatching { withProxy("0.0.0.0") }).isFailure()
    val config = withProxy("127.0.0.2").config
    val listeners = config.array("listeners")
    assertThat(listeners.first()).isEqualTo(profile.array("listeners").first())
    assertThat(config["authentication"]).isEqualTo(profile["authentication"])
    assertThat(config).doesNotContainKey("skip-auth-prefixes")
    val proxy = listeners.last().jsonObject
    assertThat(proxy.text("listen")).isEqualTo("127.0.0.2")
    assertThat(proxy.number("port")).isEqualTo(9000L)
    assertThat(proxy["users"]).isEqualTo(strings(emptyList()))
    assertThat(
        runCatching {
          androidOverlay(
            folder.root,
            config,
            defaults,
            defaults,
            InetSocketAddress("127.0.0.1", 8080),
          )
        },
      )
      .isFailure()
  }

  @Test
  fun providerPathsAreConfinedAndStable() {
    fun overlay(dir: File, path: String) =
      androidOverlay(
        dir,
        Json.parseToJsonElement(
            """
      {
        "rule-providers":{"Rules":{"type":"file","path":"$path"}},
        "proxy-providers":{"Nodes":{"type":"http","url":"https://example.org/nodes"}}
      }
    """,
          )
          .jsonObject,
        defaults,
        defaults,
      )
    val a = folder.newFolder("a")
    val b = folder.newFolder("b")
    val first = overlay(a, "./rules.yaml")
    assertThat(first.config.obj("dns").text("enhanced-mode")).isEqualTo("fake-ip")
    assertThat(first.providers.single { it.name == "Rules" }.file)
      .isEqualTo(a.resolve("providers/rules.yaml").canonicalFile)
    assertThat(first.providers).isEqualTo(overlay(a, "rules.yaml").providers)
    assertThat(overlay(b, "rules.yaml").providers.intersect(first.providers.toSet())).isEmpty()
    assertThat(runCatching { overlay(a, "../config.yaml") }).isFailure()
  }

  @Test
  fun implicitCachePrefersCurrentFileAndNeverCrossesProfiles() {
    val a = folder.newFolder("existing")
    val b = folder.newFolder("other")
    val config =
      Json.parseToJsonElement(
          """{"proxy-providers":{"P":{"type":"http","url":"http://127.0.0.1:18090/nodes"}}}""",
        )
        .jsonObject
    fun path(dir: File) = androidOverlay(dir, config, defaults, defaults).providers.single().file
    val current = path(a)
    val legacy = current.resolveSibling("34e317dabd33d8ad4fd229180ce9f885")
    checkNotNull(legacy.parentFile).mkdirs()
    legacy.writeText("old")
    assertThat(path(a)).isEqualTo(legacy)
    assertThat(path(b).name).isEqualTo(current.name)
    current.writeText("new")
    assertThat(path(a)).isEqualTo(current)
    assertThat(legacy.readText()).isEqualTo("old")
  }

  @Test
  fun subscriptionTimesAreReportedInMilliseconds() {
    assertThat(subscriptionInfo("expire=1234", "6")).isNotNull().given { status ->
      assertThat(status.subExpire).isEqualTo(1_234_000L)
      assertThat(status.subUpdateInterval).isEqualTo(21_600_000L)
    }
  }

  @Test
  fun invalidSubscriptionValuesDoNotOverflow() {
    val info =
      subscriptionInfo("upload=5; total=-2; expire=${Long.MAX_VALUE}", Long.MAX_VALUE.toString())
    assertThat(info).isNotNull().given { status ->
      assertThat(status.subUpload).isEqualTo(5L)
      assertThat(status.subTotal).isEqualTo(0L)
      assertThat(status.subExpire).isEqualTo(0L)
      assertThat(status.subUpdateInterval).isEqualTo(0L)
    }
    assertThat(subscriptionInfo(null, null)).isNull()
  }
}
