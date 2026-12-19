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
    var restartRequested = false
    lateinit var revoke: () -> Unit

    override fun started() {
      restartRequested = true
      events += "start"
    }

    override suspend fun run(revoke: () -> Unit): String? {
      this.revoke = revoke
      events += "enter"
      try {
        return failure ?: awaitCancellation()
      } finally {
        withContext(NonCancellable) { cleanup?.await() }
        events += "exit"
      }
    }

    override fun stopping() {
      restartRequested = false
    }

    override fun stopped(reason: String?) {
      restartRequested = false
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
    vpn.revoke()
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
    vpn.revoke()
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
  fun revokeFromAnOldBindingCannotStopAQueuedOrRunningReplacement() = runTest {
    val runs = ServiceRuns(backgroundScope)
    val gate = CompletableDeferred<Unit>()
    vpn.cleanup = gate
    runs.start(vpn, 1)
    val oldRevoke = vpn.revoke
    runs.stop(vpn, 2)
    runs.start(vpn, 3)
    oldRevoke()
    runCurrent()
    gate.complete(Unit)
    runCurrent()
    oldRevoke()
    runCurrent()
    assertEquals(true, vpn.restartRequested)
    assertEquals(listOf("start", "enter", "start", "exit", "enter"), vpn.events)
    runs.stop(vpn, 4)
    runCurrent()
  }

  @Test
  fun stopAndRevokeClearRestartIntentBeforeCleanupFinishes() = runTest {
    for (revoke in listOf(false, true)) {
      val runs = ServiceRuns(backgroundScope)
      val owner = Owner()
      val gate = CompletableDeferred<Unit>()
      owner.cleanup = gate
      runs.start(owner, 1)
      if (revoke) owner.revoke() else runs.stop(owner, 2)
      runCurrent()
      assertEquals(false, owner.restartRequested)
      assertEquals(listOf("start", "enter"), owner.events)
      gate.complete(Unit)
      runCurrent()
    }
  }

  @Test
  fun stickyRestartRequiresAnOutstandingRequestAndCannotReplaceProxyMode() = runTest {
    val runs = ServiceRuns(backgroundScope)
    assertEquals(false, runs.restore(vpn, 1, requested = false))
    assertEquals(listOf("release 1"), vpn.events)
    assertEquals(true, runs.restore(vpn, 2, requested = true))
    assertEquals(true, runs.restore(vpn, 3, requested = true))
    val proxy = Owner()
    runs.start(proxy, 1)
    runCurrent()
    assertEquals(false, runs.restore(vpn, 4, requested = true))
    assertEquals(
      listOf("release 1", "start", "enter", "release 3", "exit", "release 4"),
      vpn.events,
    )
    assertEquals(listOf("start", "enter"), proxy.events)
    runs.stop(proxy, 2)
    runCurrent()
  }

  @Test
  fun delayedStickyRestartCannotUndoAnExplicitStop() = runTest {
    val runs = ServiceRuns(backgroundScope)
    val gate = CompletableDeferred<Unit>()
    vpn.cleanup = gate
    runs.start(vpn, 1)
    runs.stop(vpn, 2)
    runCurrent()
    assertEquals(false, runs.restore(vpn, 3, requested = true))
    gate.complete(Unit)
    runCurrent()
    assertEquals(listOf("start", "enter", "exit", "stop", "release 3"), vpn.events)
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
    vpn.revoke()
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
