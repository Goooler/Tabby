package com.github.kr328.clash.settings.vm

import com.github.kr328.clash.core.ProxyCore
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.LogLevel
import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.core.model.RoutingMode
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.glue.util.withCore
import com.github.kr328.clash.settings.model.OverrideValues

internal class AndroidOverrideRepository : OverrideRepository {
  private val slot = ProxyCore.OverrideSlot.Persist

  override suspend fun load() = withCore { queryOverride(slot).toValues() }

  override suspend fun save(values: OverrideValues) = withCore {
    patchOverride(slot, values.toConfiguration())
  }

  override suspend fun clear() = withCore { clearOverride(slot) }
}

internal fun ConfigurationOverride.toValues() =
  OverrideValues(
    httpPort = httpPort,
    socksPort = socksPort,
    mixedPort = mixedPort,
    authentication = authentication,
    allowLan = allowLan,
    bindAddress = bindAddress,
    mode = mode?.let { RoutingMode.valueOf(it.name) },
    logLevel = logLevel?.let { LogLevel.valueOf(it.name) },
    ipv6 = ipv6,
    externalController = externalController,
    externalControllerCors = externalControllerCors.toValues(),
    secret = secret,
    hosts = hosts,
    unifiedDelay = unifiedDelay,
    tcpConcurrent = tcpConcurrent,
    findProcessMode = findProcessMode?.let { OverrideValues.FindProcessMode.valueOf(it.name) },
    dns = dns.toValues(),
    app = app.toValues(),
    sniffer = sniffer.toValues(),
    geoxurl = geoxurl.toValues(),
    revision = revision,
  )

internal fun OverrideValues.toConfiguration() =
  ConfigurationOverride(
    httpPort = httpPort,
    socksPort = socksPort,
    mixedPort = mixedPort,
    authentication = authentication,
    allowLan = allowLan,
    bindAddress = bindAddress,
    mode = mode?.let { TunnelState.Mode.valueOf(it.name) },
    logLevel = logLevel?.let { LogMessage.Level.valueOf(it.name) },
    ipv6 = ipv6,
    externalController = externalController,
    externalControllerCors = externalControllerCors.toConfiguration(),
    secret = secret,
    hosts = hosts,
    unifiedDelay = unifiedDelay,
    tcpConcurrent = tcpConcurrent,
    findProcessMode =
      findProcessMode?.let { ConfigurationOverride.FindProcessMode.valueOf(it.name) },
    dns = dns.toConfiguration(),
    app = app.toConfiguration(),
    sniffer = sniffer.toConfiguration(),
    geoxurl = geoxurl.toConfiguration(),
    revision = revision,
  )

private fun ConfigurationOverride.Dns.toValues() =
  OverrideValues.Dns(
    enable = enable,
    preferH3 = preferH3,
    listen = listen,
    ipv6 = ipv6,
    useHosts = useHosts,
    enhancedMode = enhancedMode?.let { OverrideValues.DnsEnhancedMode.valueOf(it.name) },
    nameServer = nameServer,
    fallback = fallback,
    defaultServer = defaultServer,
    fakeIpFilter = fakeIpFilter,
    fakeIPFilterMode = fakeIPFilterMode?.let { OverrideValues.FilterMode.valueOf(it.name) },
    fallbackFilter = fallbackFilter.toValues(),
    nameserverPolicy = nameserverPolicy,
  )

private fun OverrideValues.Dns.toConfiguration() =
  ConfigurationOverride.Dns(
    enable = enable,
    preferH3 = preferH3,
    listen = listen,
    ipv6 = ipv6,
    useHosts = useHosts,
    enhancedMode = enhancedMode?.let { ConfigurationOverride.DnsEnhancedMode.valueOf(it.name) },
    nameServer = nameServer,
    fallback = fallback,
    defaultServer = defaultServer,
    fakeIpFilter = fakeIpFilter,
    fakeIPFilterMode = fakeIPFilterMode?.let { ConfigurationOverride.FilterMode.valueOf(it.name) },
    fallbackFilter = fallbackFilter.toConfiguration(),
    nameserverPolicy = nameserverPolicy,
  )

private fun ConfigurationOverride.DnsFallbackFilter.toValues() =
  OverrideValues.DnsFallbackFilter(
    geoIp = geoIp,
    geoIpCode = geoIpCode,
    ipcidr = ipcidr,
    domain = domain,
  )

private fun OverrideValues.DnsFallbackFilter.toConfiguration() =
  ConfigurationOverride.DnsFallbackFilter(
    geoIp = geoIp,
    geoIpCode = geoIpCode,
    ipcidr = ipcidr,
    domain = domain,
  )

private fun ConfigurationOverride.App.toValues() =
  OverrideValues.App(
    appendSystemDns = appendSystemDns,
  )

private fun OverrideValues.App.toConfiguration() =
  ConfigurationOverride.App(
    appendSystemDns = appendSystemDns,
  )

private fun ConfigurationOverride.Sniffer.toValues() =
  OverrideValues.Sniffer(
    enable = enable,
    sniff = sniff.toValues(),
    forceDnsMapping = forceDnsMapping,
    parsePureIp = parsePureIp,
    overrideDestination = overrideDestination,
    forceDomain = forceDomain,
    skipDomain = skipDomain,
    skipSrcAddress = skipSrcAddress,
    skipDstAddress = skipDstAddress,
  )

private fun OverrideValues.Sniffer.toConfiguration() =
  ConfigurationOverride.Sniffer(
    enable = enable,
    sniff = sniff.toConfiguration(),
    forceDnsMapping = forceDnsMapping,
    parsePureIp = parsePureIp,
    overrideDestination = overrideDestination,
    forceDomain = forceDomain,
    skipDomain = skipDomain,
    skipSrcAddress = skipSrcAddress,
    skipDstAddress = skipDstAddress,
  )

private fun ConfigurationOverride.GeoXUrl.toValues() =
  OverrideValues.GeoXUrl(
    geoip = geoip,
    mmdb = mmdb,
    geosite = geosite,
  )

private fun OverrideValues.GeoXUrl.toConfiguration() =
  ConfigurationOverride.GeoXUrl(
    geoip = geoip,
    mmdb = mmdb,
    geosite = geosite,
  )

private fun ConfigurationOverride.ExternalControllerCors.toValues() =
  OverrideValues.ExternalControllerCors(
    allowOrigins = allowOrigins,
    allowPrivateNetwork = allowPrivateNetwork,
  )

private fun OverrideValues.ExternalControllerCors.toConfiguration() =
  ConfigurationOverride.ExternalControllerCors(
    allowOrigins = allowOrigins,
    allowPrivateNetwork = allowPrivateNetwork,
  )

private fun ConfigurationOverride.Sniff.toValues() =
  OverrideValues.Sniff(
    http = http.toValues(),
    tls = tls.toValues(),
    quic = quic.toValues(),
  )

private fun OverrideValues.Sniff.toConfiguration() =
  ConfigurationOverride.Sniff(
    http = http.toConfiguration(),
    tls = tls.toConfiguration(),
    quic = quic.toConfiguration(),
  )

private fun ConfigurationOverride.ProtocolConfig.toValues() =
  OverrideValues.ProtocolConfig(
    ports = ports,
    overrideDestination = overrideDestination,
  )

private fun OverrideValues.ProtocolConfig.toConfiguration() =
  ConfigurationOverride.ProtocolConfig(
    ports = ports,
    overrideDestination = overrideDestination,
  )
