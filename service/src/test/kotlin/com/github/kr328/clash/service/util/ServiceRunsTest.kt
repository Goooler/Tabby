package com.github.kr328.clash.service.util

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ServiceRunsTest {
  private class Owner : ServiceRuns.Owner {
    val events = mutableListOf<String>()
    var cleanup: CompletableDeferred<Unit>? = null
    var failure: String? = null

    override fun started() {
      events += "start"
    }

    override suspend fun run(): String? {
      events += "enter"
      try {
        return failure ?: awaitCancellation()
      } finally {
        withContext(NonCancellable) { cleanup?.await() }
        events += "exit"
      }
    }

    override fun stopped(reason: String?) {
      events += reason ?: "stop"
    }

    override fun release(startId: Int) {
      events += "release $startId"
    }
  }

  private val vpn = Owner()

  @Test
  fun duplicateStartsKeepTheRunAndReleaseTheLatestStartIdOnRevoke() = runTest {
    val runs = ServiceRuns(backgroundScope)
    runs.start(vpn, 1)
    runs.start(vpn, 2)
    runs.revoke(vpn)
    runCurrent()
    runs.destroy(vpn)
    assertEquals(listOf("start", "enter", "exit", "stop", "release 2"), vpn.events)
  }

  @Test
  fun stopDuringStartupCancelsEvenWithoutAReceiver() = runTest {
    val runs = ServiceRuns(backgroundScope)
    runs.start(vpn, 1)
    runs.stop(vpn, 2)
    runs.stop(vpn, 3)
    runCurrent()
    assertEquals(listOf("start", "enter", "exit", "stop", "release 3"), vpn.events)
  }

  @Test
  fun lateRevokeAndOldCleanupCannotStopReplacement() = runTest {
    val runs = ServiceRuns(backgroundScope)
    val gate = CompletableDeferred<Unit>()
    vpn.cleanup = gate
    runs.start(vpn, 1)
    runs.revoke(vpn)
    runs.stop(vpn, 2)
    runs.start(vpn, 3)
    runCurrent()
    assertEquals(listOf("start", "enter", "start"), vpn.events)
    gate.complete(Unit)
    runCurrent()
    assertEquals(listOf("start", "enter", "start", "exit", "enter"), vpn.events)
    runs.stop(vpn, 4)
    runCurrent()
    assertEquals(listOf("exit", "stop", "release 4"), vpn.events.takeLast(3))
  }

  @Test
  fun stopWhileQueuedNeverOpensAnotherTunnel() = runTest {
    val runs = ServiceRuns(backgroundScope)
    val gate = CompletableDeferred<Unit>()
    vpn.cleanup = gate
    runs.start(vpn, 1)
    runs.stop(vpn, 2)
    runs.start(vpn, 3)
    runs.stop(vpn, 4)
    runCurrent()
    gate.complete(Unit)
    runCurrent()
    assertEquals(1, vpn.events.count { it == "enter" })
    assertEquals(1, vpn.events.count { it == "stop" })
    assertEquals(listOf("release 4"), vpn.events.filter { it.startsWith("release") })
  }

  @Test
  fun switchingServicesReleasesOnlyTheOldOwner() = runTest {
    val runs = ServiceRuns(backgroundScope)
    val proxy = Owner()
    runs.start(vpn, 10)
    runs.start(proxy, 1)
    runs.destroy(vpn)
    runs.revoke(vpn)
    runCurrent()
    assertEquals(listOf("start", "enter", "release 10", "exit"), vpn.events)
    assertEquals(listOf("start", "enter"), proxy.events)
    runs.destroy(proxy)
    runs.destroy(proxy)
    runCurrent()
    assertEquals(listOf("start", "enter", "stop", "exit"), proxy.events)
  }

  @Test
  fun idleStopDoesNotLaunchTheCore() = runTest {
    val runs = ServiceRuns(backgroundScope)
    runs.stop(vpn, 1)
    assertEquals(listOf("release 1"), vpn.events)
  }

  @Test
  fun failedRunPublishesItsReasonExactlyOnce() = runTest {
    val runs = ServiceRuns(backgroundScope)
    vpn.failure = "configuration error"
    runs.start(vpn, 1)
    runs.destroy(vpn)
    assertEquals(listOf("start", "enter", "exit", "configuration error", "release 1"), vpn.events)
  }
}
