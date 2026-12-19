package com.github.kr328.clash.core.concord

import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.TunnelState
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfilesTest {
  @get:Rule val folder = TemporaryFolder()
  private val defaults = ConfigurationOverride()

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
    check(overlay.host.text("externalController") == "" && overlay.host.text("secret") == "")
    with(overlay.config) {
      check("external-controller" !in this && "secret" !in this)
      check(text("mode") == "rule" && number("mixed-port") == 9001L)
      check(array("listeners").single().jsonObject.number("port") == 7891L)
      check(!obj("tun").flag("enable") && !obj("tun").flag("auto-route"))
      val dns = obj("dns")
      check(dns.flag("respect-rules") && dns.flag("prefer-h3") && dns.text("ipv6") == "false")
      check(dns.array("nameserver") == strings(listOf("1.1.1.1", "system://")))
    }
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
    check(first.config.obj("dns").text("enhanced-mode") == "fake-ip")
    check(
      first.providers.single { it.name == "Rules" }.file ==
        a.resolve("providers/rules.yaml").canonicalFile,
    )
    check(first.providers == overlay(a, "rules.yaml").providers)
    check(overlay(b, "rules.yaml").providers.none { it in first.providers })
    check(runCatching { overlay(a, "../config.yaml") }.isFailure)
  }

  @Test
  fun invalidSubscriptionValuesDoNotOverflow() {
    val status =
      checkNotNull(
        subscriptionInfo("upload=5; total=-2; expire=${Long.MAX_VALUE}", Long.MAX_VALUE.toString()),
      )
    check(
      status.subUpload == 5L &&
        status.subTotal == 0L &&
        status.subExpire == 0L &&
        status.subUpdateInterval == 0L,
    )
    check(subscriptionInfo(null, null) == null)
  }
}
