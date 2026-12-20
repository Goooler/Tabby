package com.github.kr328.clash.settings.model

import com.github.kr328.clash.core.model.LogLevel
import com.github.kr328.clash.core.model.RoutingMode

internal data class OverrideValues(
  val httpPort: Int? = null,
  val socksPort: Int? = null,
  val mixedPort: Int? = null,
  val authentication: List<String>? = null,
  val allowLan: Boolean? = null,
  val bindAddress: String? = null,
  val mode: RoutingMode? = null,
  val logLevel: LogLevel? = null,
  val ipv6: Boolean? = null,
  val externalController: String? = null,
  val externalControllerCors: ExternalControllerCors = ExternalControllerCors(),
  val secret: String? = null,
  val hosts: Map<String, String>? = null,
  val unifiedDelay: Boolean? = null,
  val tcpConcurrent: Boolean? = null,
  val findProcessMode: FindProcessMode? = null,
  val dns: Dns = Dns(),
  val app: App = App(),
  val sniffer: Sniffer = Sniffer(),
  val geoxurl: GeoXUrl = GeoXUrl(),
  val revision: Int = 0,
) {
  data class Dns(
    val enable: Boolean? = null,
    val preferH3: Boolean? = null,
    val listen: String? = null,
    val ipv6: Boolean? = null,
    val useHosts: Boolean? = null,
    val enhancedMode: DnsEnhancedMode? = null,
    val nameServer: List<String>? = null,
    val fallback: List<String>? = null,
    val defaultServer: List<String>? = null,
    val fakeIpFilter: List<String>? = null,
    val fakeIPFilterMode: FilterMode? = null,
    val fallbackFilter: DnsFallbackFilter = DnsFallbackFilter(),
    val nameserverPolicy: Map<String, String>? = null,
  )

  data class DnsFallbackFilter(
    val geoIp: Boolean? = null,
    val geoIpCode: String? = null,
    val ipcidr: List<String>? = null,
    val domain: List<String>? = null,
  )

  data class App(val appendSystemDns: Boolean? = null)

  enum class FindProcessMode {
    Off,
    Strict,
    Always,
  }

  enum class DnsEnhancedMode {
    None,
    Mapping,
    FakeIp,
  }

  enum class FilterMode {
    BlackList,
    WhiteList,
    Rule,
  }

  data class Sniffer(
    val enable: Boolean? = null,
    val sniff: Sniff = Sniff(),
    val forceDnsMapping: Boolean? = null,
    val parsePureIp: Boolean? = null,
    val overrideDestination: Boolean? = null,
    val forceDomain: List<String>? = null,
    val skipDomain: List<String>? = null,
    val skipSrcAddress: List<String>? = null,
    val skipDstAddress: List<String>? = null,
  )

  data class GeoXUrl(
    val geoip: String? = null,
    val mmdb: String? = null,
    val geosite: String? = null,
  )

  data class ExternalControllerCors(
    val allowOrigins: List<String>? = null,
    val allowPrivateNetwork: Boolean? = null,
  )

  data class Sniff(
    val http: ProtocolConfig = ProtocolConfig(),
    val tls: ProtocolConfig = ProtocolConfig(),
    val quic: ProtocolConfig = ProtocolConfig(),
  )

  data class ProtocolConfig(
    val ports: List<String>? = null,
    val overrideDestination: Boolean? = null,
  )
}
