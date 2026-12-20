package com.github.kr328.clash.service.runtime.module

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** One best non-VPN network. Android serializes the three callbacks on the same handler. */
internal class PhysicalNetwork<N : Any>(private val lookup: (N) -> List<String>?) {
  private data class Link<N>(val network: N?, val dns: List<String>?)

  private val selected = MutableStateFlow(Link<N>(null, emptyList()))

  fun available(network: N) {
    if (network != selected.value.network) selected.value = Link(network, null)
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
    selected.debounce(200.milliseconds).collect { link ->
      if (link != selected.value) return@collect
      val network = link.network
      if (underlyingNetwork != network) {
        underlying(network)
        underlyingNetwork = network
      }
      // A pending callback is different from an explicit empty list or a lost link.
      // Query outside NetworkCallback and let newer callbacks supersede this snapshot.
      val dns = link.dns ?: network?.let(lookup)?.distinct() ?: return@collect
      if (link != selected.value) return@collect
      // A full reset closes every connection. Remember the last acknowledged network
      // across an outage, and never reset on startup or a resolver-only change.
      val reset = network != null && lastConnected != null && lastConnected != network
      if (reset || lastDns != dns) {
        // Do not cancel an in-flight reset. A newer callback can supersede a pending retry.
        while (!publish(dns, reset)) {
          if (withTimeoutOrNull(1.seconds) { selected.first { it != link } } != null) return@collect
        }
        lastDns = dns
      }
      if (network != null) lastConnected = network
    }
  }
}
