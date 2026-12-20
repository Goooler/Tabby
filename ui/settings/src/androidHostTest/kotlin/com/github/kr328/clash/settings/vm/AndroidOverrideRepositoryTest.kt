package com.github.kr328.clash.settings.vm

import assertk.assertThat
import assertk.assertions.isEqualTo
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.core.model.TunnelState
import org.junit.Test

class AndroidOverrideRepositoryTest {
  @Test
  fun editorRoundTripPreservesBinderFields() {
    val original =
      ConfigurationOverride(
        httpPort = 8080,
        socksPort = 1080,
        mixedPort = 7890,
        mode = TunnelState.Mode.Global,
        logLevel = LogMessage.Level.Warning,
        hosts = linkedMapOf("second" to "2", "first" to "1"),
        findProcessMode = ConfigurationOverride.FindProcessMode.Strict,
        externalControllerCors =
          ConfigurationOverride.ExternalControllerCors(listOf("http://localhost"), false),
        dns =
          ConfigurationOverride.Dns(
            enhancedMode = ConfigurationOverride.DnsEnhancedMode.FakeIp,
            fakeIPFilterMode = ConfigurationOverride.FilterMode.Rule,
            fallbackFilter =
              ConfigurationOverride.DnsFallbackFilter(domain = listOf("example.com")),
            nameserverPolicy = mapOf("example.com" to "127.0.0.1"),
          ),
        sniffer =
          ConfigurationOverride.Sniffer(
            sniff =
              ConfigurationOverride.Sniff(
                tls = ConfigurationOverride.ProtocolConfig(listOf("443"), true),
              ),
          ),
        app = ConfigurationOverride.App(true),
        geoxurl = ConfigurationOverride.GeoXUrl(mmdb = "https://example.com/db"),
        revision = 3,
      )
    val result = original.toValues().toConfiguration()
    assertThat(result).isEqualTo(original)
    assertThat(result.hosts?.keys?.toList()).isEqualTo(listOf("second", "first"))
  }
}
