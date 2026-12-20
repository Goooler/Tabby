package com.github.kr328.clash.settings.vm

import com.github.kr328.clash.core.model.LogLevel
import com.github.kr328.clash.core.model.RoutingMode
import com.github.kr328.clash.settings.model.OverrideValues
import com.github.kr328.clash.settings.ui.OverrideSettingsActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update

internal class OverrideSettingsViewModel(repository: OverrideRepository, scope: CoroutineScope) :
  OverrideEditor(repository, scope), OverrideSettingsActions {
  override fun updateHttpPort(value: Int?) = values.update { it.copy(httpPort = value) }

  override fun updateSocksPort(value: Int?) = values.update { it.copy(socksPort = value) }

  override fun updateMixedPort(value: Int?) = values.update { it.copy(mixedPort = value) }

  override fun updateAuthentication(value: List<String>?) = values.update {
    it.copy(authentication = value)
  }

  override fun updateAllowLan(value: Boolean?) = values.update { it.copy(allowLan = value) }

  override fun updateIpv6(value: Boolean?) = values.update { it.copy(ipv6 = value) }

  override fun updateBindAddress(value: String?) = values.update {
    it.copy(bindAddress = value)
  }

  override fun updateExternalController(value: String?) = values.update {
    it.copy(externalController = value)
  }

  override fun updateAllowOrigins(value: List<String>?) = values.update {
    it.copy(externalControllerCors = it.externalControllerCors.copy(allowOrigins = value))
  }

  override fun updateAllowPrivateNetwork(value: Boolean?) = values.update {
    it.copy(externalControllerCors = it.externalControllerCors.copy(allowPrivateNetwork = value))
  }

  override fun updateSecret(value: String?) = values.update { it.copy(secret = value) }

  override fun updateMode(value: RoutingMode?) = values.update { it.copy(mode = value) }

  override fun updateLogLevel(value: LogLevel?) = values.update {
    it.copy(logLevel = value)
  }

  override fun updateHosts(value: Map<String, String>?) = values.update {
    it.copy(
      hosts = value,
      // Force a new state emission when only map iteration order changes after reordering.
      revision = it.revision + 1,
    )
  }

  override fun updateDnsEnable(value: Boolean?) = values.update {
    it.copy(dns = it.dns.copy(enable = value))
  }

  override fun updateDnsPreferH3(value: Boolean?) = values.update {
    it.copy(dns = it.dns.copy(preferH3 = value))
  }

  override fun updateDnsListen(value: String?) = values.update {
    it.copy(dns = it.dns.copy(listen = value))
  }

  override fun updateAppendSystemDns(value: Boolean?) = values.update {
    it.copy(app = it.app.copy(appendSystemDns = value))
  }

  override fun updateDnsIpv6(value: Boolean?) = values.update {
    it.copy(dns = it.dns.copy(ipv6 = value))
  }

  override fun updateDnsUseHosts(value: Boolean?) = values.update {
    it.copy(dns = it.dns.copy(useHosts = value))
  }

  override fun updateDnsEnhancedMode(value: OverrideValues.DnsEnhancedMode?) = values.update {
    it.copy(dns = it.dns.copy(enhancedMode = value))
  }

  override fun updateDnsNameServer(value: List<String>?) = values.update {
    it.copy(dns = it.dns.copy(nameServer = value))
  }

  override fun updateDnsFallback(value: List<String>?) = values.update {
    it.copy(dns = it.dns.copy(fallback = value))
  }

  override fun updateDnsDefaultServer(value: List<String>?) = values.update {
    it.copy(dns = it.dns.copy(defaultServer = value))
  }

  override fun updateDnsFakeIpFilter(value: List<String>?) = values.update {
    it.copy(dns = it.dns.copy(fakeIpFilter = value))
  }

  override fun updateDnsFakeIpFilterMode(value: OverrideValues.FilterMode?) = values.update {
    it.copy(dns = it.dns.copy(fakeIPFilterMode = value))
  }

  override fun updateDnsGeoIpFallback(value: Boolean?) = values.update {
    it.copy(dns = it.dns.copy(fallbackFilter = it.dns.fallbackFilter.copy(geoIp = value)))
  }

  override fun updateDnsGeoIpCode(value: String?) = values.update {
    it.copy(dns = it.dns.copy(fallbackFilter = it.dns.fallbackFilter.copy(geoIpCode = value)))
  }

  override fun updateDnsDomainFallback(value: List<String>?) = values.update {
    it.copy(dns = it.dns.copy(fallbackFilter = it.dns.fallbackFilter.copy(domain = value)))
  }

  override fun updateDnsIpcidrFallback(value: List<String>?) = values.update {
    it.copy(dns = it.dns.copy(fallbackFilter = it.dns.fallbackFilter.copy(ipcidr = value)))
  }

  override fun updateDnsNameserverPolicy(value: Map<String, String>?) = values.update {
    it.copy(
      dns = it.dns.copy(nameserverPolicy = value),
      // Force a new state emission when only map iteration order changes after reordering.
      revision = it.revision + 1,
    )
  }
}
