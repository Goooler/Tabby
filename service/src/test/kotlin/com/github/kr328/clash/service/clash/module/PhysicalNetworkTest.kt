package com.github.kr328.clash.service.clash.module

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
    advanceTimeBy(201)
    assertEquals(listOf(wifi to false), requests)
    requests.clear()
  }

  @Test
  fun sameNetworkAndDnsOnlyChangesDoNotReset() = runTest {
    start()
    link.available(1)
    link.properties(1, wifi)
    advanceTimeBy(250)
    link.properties(1, mobile)
    advanceTimeBy(250)
    assertEquals(listOf(mobile to false), requests)
    assertEquals(listOf(1), underlying)
  }

  @Test
  fun handoverIgnoresLateCallbacksAndResetsEvenWithSameDns() = runTest {
    start()
    link.available(2)
    link.properties(2, wifi)
    link.properties(1, mobile)
    link.lost(1)
    advanceTimeBy(199)
    assertEquals(emptyList<Any>(), requests)
    advanceTimeBy(2)
    assertEquals(listOf(wifi to true), requests)
    assertEquals(listOf(1, 2), underlying)
  }

  @Test
  fun delayedPropertiesUseTheNewLinksDnsOnlyOnce() = runTest {
    start()
    lookup = { network ->
      check(network == 2)
      mobile + mobile
    }
    link.available(2)
    advanceTimeBy(250)
    assertEquals(listOf(mobile to true), requests)
    lookup = { error("Explicit properties must win") }
    link.properties(2, mobile)
    advanceTimeBy(250)
    link.properties(2, emptyList())
    advanceTimeBy(250)
    assertEquals(listOf(mobile to true, emptyList<String>() to false), requests)
  }

  @Test
  fun missingSnapshotWaitsForPropertiesWithoutClearingDns() = runTest {
    start()
    link.available(2)
    advanceTimeBy(250)
    assertEquals(listOf(1, 2), underlying)
    check(requests.isEmpty())
    link.properties(2, mobile)
    advanceTimeBy(250)
    assertEquals(listOf(mobile to true), requests)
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
    advanceTimeBy(500)
    assertEquals(listOf(wifi to true), requests)
  }

  @Test
  fun transientChangesAreCoalesced() = runTest {
    start()
    link.lost(1)
    advanceTimeBy(80)
    link.available(2)
    link.properties(2, mobile)
    advanceTimeBy(80)
    link.available(1)
    link.properties(1, wifi)
    advanceTimeBy(300)
    assertEquals(0, requests.size)
    assertEquals(listOf(1), underlying)
  }

  @Test
  fun outageClearsDnsAndRemembersLastConnectedLink() = runTest {
    start()
    link.lost(1)
    advanceTimeBy(250)
    link.available(1)
    link.properties(1, wifi)
    advanceTimeBy(250)
    link.lost(1)
    advanceTimeBy(250)
    link.available(2)
    link.properties(2, mobile)
    advanceTimeBy(250)
    val clear = emptyList<String>() to false
    assertEquals(listOf(clear, wifi to false, clear, mobile to true), requests)
    assertEquals(listOf(1, null, 1, null, 2), underlying)
  }

  @Test
  fun rejectedResetRetriesWithoutAnotherCallback() = runTest {
    var reject = false
    start { !reject }
    reject = true
    link.available(2)
    link.properties(2, mobile)
    advanceTimeBy(1100)
    assertEquals(listOf(mobile to true), requests)
    reject = false
    advanceTimeBy(1200)
    assertEquals(listOf(mobile to true, mobile to true), requests)
  }

  @Test
  fun returningToPreviousLinkSupersedesRejectedReset() = runTest {
    var reject = false
    start { !reject }
    reject = true
    link.available(2)
    link.properties(2, mobile)
    advanceTimeBy(250)
    link.available(1)
    link.properties(1, wifi)
    advanceTimeBy(1500)
    assertEquals(listOf(mobile to true), requests)
    assertEquals(listOf(1, 2, 1), underlying)
  }

  @Test
  fun inFlightResetIsAcknowledgedBeforeReturningToWifi() = runTest {
    val ack = CompletableDeferred<Boolean>()
    start { if (underlying.last() == 2) ack.await() else true }
    link.available(2)
    link.properties(2, mobile)
    advanceTimeBy(250)
    link.available(1)
    link.properties(1, wifi)
    advanceTimeBy(250)
    ack.complete(true)
    advanceTimeBy(300)
    assertEquals(listOf(mobile to true, wifi to true), requests)
  }
}
