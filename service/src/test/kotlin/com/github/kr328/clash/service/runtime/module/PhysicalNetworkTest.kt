package com.github.kr328.clash.service.runtime.module

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PhysicalNetworkTest {
  private var lookup: (Int) -> List<String>? = { null }
  private val link = PhysicalNetwork<Int> { lookup(it) }
  private val underlying = mutableListOf<Int?>()
  private val requests = mutableListOf<Pair<List<String>, Boolean>>()
  private val wifi = listOf("192.0.2.1:53")
  private val mobile = listOf("[2001:db8::1]:53")

  private fun TestScope.start(accept: suspend () -> Boolean = { true }) {
    backgroundScope.launch {
      link.observe({ underlying.add(it) }) { dns, reset ->
        requests.add(dns to reset)
        accept()
      }
    }
    link.available(1)
    link.properties(1, wifi + wifi)
    advanceTimeBy(201.milliseconds)
    assertThat(requests).containsExactly(wifi to false)
    requests.clear()
  }

  @Test
  fun sameNetworkAndDnsOnlyChangesDoNotReset() = runTest {
    start()
    link.available(1)
    link.properties(1, wifi)
    advanceTimeBy(250.milliseconds)
    link.properties(1, mobile)
    advanceTimeBy(250.milliseconds)
    assertThat(requests).containsExactly(mobile to false)
    assertThat(underlying).containsExactly(1)
  }

  @Test
  fun handoverIgnoresLateCallbacksAndResetsEvenWithSameDns() = runTest {
    start()
    link.available(2)
    link.properties(2, wifi)
    link.properties(1, mobile)
    link.lost(1)
    advanceTimeBy(199.milliseconds)
    assertThat(requests).isEmpty()
    advanceTimeBy(2.milliseconds)
    assertThat(requests).containsExactly(wifi to true)
    assertThat(underlying).containsExactly(1, 2)
  }

  @Test
  fun delayedPropertiesUseTheNewLinksDnsOnlyOnce() = runTest {
    start()
    lookup = { network ->
      assertThat(network).isEqualTo(2)
      mobile + mobile
    }
    link.available(2)
    advanceTimeBy(250.milliseconds)
    assertThat(requests).containsExactly(mobile to true)
    lookup = { error("Explicit properties must win") }
    link.properties(2, mobile)
    advanceTimeBy(250.milliseconds)
    link.properties(2, emptyList())
    advanceTimeBy(250.milliseconds)
    assertThat(requests).containsExactly(mobile to true, emptyList<String>() to false)
  }

  @Test
  fun missingSnapshotWaitsForPropertiesWithoutClearingDns() = runTest {
    start()
    link.available(2)
    advanceTimeBy(250.milliseconds)
    assertThat(underlying).containsExactly(1, 2)
    assertThat(requests).isEmpty()
    link.properties(2, mobile)
    advanceTimeBy(250.milliseconds)
    assertThat(requests).containsExactly(mobile to true)
  }

  @Test
  fun aSupersededSnapshotCannotPublishStaleDns() = runTest {
    start()
    lookup = {
      link.available(3)
      link.properties(3, wifi)
      mobile
    }
    link.available(2)
    advanceTimeBy(500.milliseconds)
    assertThat(requests).containsExactly(wifi to true)
  }

  @Test
  fun transientChangesAreCoalesced() = runTest {
    start()
    link.lost(1)
    advanceTimeBy(80.milliseconds)
    link.available(2)
    link.properties(2, mobile)
    advanceTimeBy(80.milliseconds)
    link.available(1)
    link.properties(1, wifi)
    advanceTimeBy(300.milliseconds)
    assertThat(requests).isEmpty()
    assertThat(underlying).containsExactly(1)
  }

  @Test
  fun outageClearsDnsAndRemembersLastConnectedLink() = runTest {
    start()
    link.lost(1)
    advanceTimeBy(250.milliseconds)
    link.available(1)
    link.properties(1, wifi)
    advanceTimeBy(250.milliseconds)
    link.lost(1)
    advanceTimeBy(250.milliseconds)
    link.available(2)
    link.properties(2, mobile)
    advanceTimeBy(250.milliseconds)
    val clear = emptyList<String>() to false
    assertThat(requests).containsExactly(clear, wifi to false, clear, mobile to true)
    assertThat(underlying).containsExactly(1, null, 1, null, 2)
  }

  @Test
  fun rejectedResetRetriesWithoutAnotherCallback() = runTest {
    var reject = false
    start { !reject }
    reject = true
    link.available(2)
    link.properties(2, mobile)
    advanceTimeBy(1100.milliseconds)
    assertThat(requests).containsExactly(mobile to true)
    reject = false
    advanceTimeBy(1200.milliseconds)
    assertThat(requests).containsExactly(mobile to true, mobile to true)
  }

  @Test
  fun returningToPreviousLinkSupersedesRejectedReset() = runTest {
    var reject = false
    start { !reject }
    reject = true
    link.available(2)
    link.properties(2, mobile)
    advanceTimeBy(250.milliseconds)
    link.available(1)
    link.properties(1, wifi)
    advanceTimeBy(1500.milliseconds)
    assertThat(requests).containsExactly(mobile to true)
    assertThat(underlying).containsExactly(1, 2, 1)
  }

  @Test
  fun inFlightResetIsAcknowledgedBeforeReturningToWifi() = runTest {
    val ack = CompletableDeferred<Boolean>()
    start { if (underlying.last() == 2) ack.await() else true }
    link.available(2)
    link.properties(2, mobile)
    advanceTimeBy(250.milliseconds)
    link.available(1)
    link.properties(1, wifi)
    advanceTimeBy(250.milliseconds)
    ack.complete(true)
    advanceTimeBy(300.milliseconds)
    assertThat(requests).containsExactly(mobile to true, wifi to true)
  }
}
