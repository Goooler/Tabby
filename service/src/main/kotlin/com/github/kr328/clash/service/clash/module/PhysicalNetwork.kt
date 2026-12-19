package com.github.kr328.clash.service.clash.module

import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** One best non-VPN network. Android serializes the three callbacks on the same handler. */
internal class PhysicalNetwork<N : Any> {
  private data class Link<N>(val network: N?, val dns: List<String>)

  private val selected = MutableStateFlow(Link<N>(null, emptyList()))

  fun available(network: N) {
    if (network != selected.value.network) selected.value = Link(network, emptyList())
  }

  fun properties(network: N, servers: List<String>) {
    if (network == selected.value.network) selected.value = Link(network, servers.distinct())
  }

  fun lost(network: N) {
    if (network == selected.value.network) selected.value = Link(null, emptyList())
  }

  @OptIn(FlowPreview::class)
  suspend fun observe(
    underlying: suspend (N?) -> Unit,
    publish: suspend (List<String>, Boolean) -> Boolean,
  ) {
    var underlyingNetwork: N? = null
    var lastConnected: N? = null
    var lastDns = emptyList<String>()
    selected.debounce(200).collect { link ->
      if (link != selected.value) return@collect
      val network = link.network
      if (underlyingNetwork != network) {
        underlying(network)
        underlyingNetwork = network
      }
      // A full reset closes every connection. Remember the last acknowledged network
      // across an outage, and never reset on startup or a resolver-only change.
      val reset = network != null && lastConnected != null && lastConnected != network
      if (reset || lastDns != link.dns) {
        // Do not cancel an in-flight reset. A newer callback can supersede a pending retry.
        while (!publish(link.dns, reset)) {
          if (withTimeoutOrNull(1000) { selected.first { it != link } } != null) return@collect
        }
        lastDns = link.dns
      }
      if (network != null) lastConnected = network
    }
  }
}
