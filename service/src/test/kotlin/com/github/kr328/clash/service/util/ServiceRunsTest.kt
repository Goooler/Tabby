package com.github.kr328.clash.service.util

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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
    assertThat(vpn.events).containsExactly("start", "enter", "exit", "stop", "release 2")
  }

  @Test
  fun stopDuringStartupCancelsEvenWithoutAReceiver() = runTest {
    val runs = ServiceRuns(backgroundScope)
    runs.start(vpn, 1)
    runs.stop(vpn, 2)
    runs.stop(vpn, 3)
    runCurrent()
    assertThat(vpn.events).containsExactly("start", "enter", "exit", "stop", "release 3")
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
    assertThat(vpn.events).containsExactly("start", "enter", "start")
    gate.complete(Unit)
    runCurrent()
    assertThat(vpn.events).containsExactly("start", "enter", "start", "exit", "enter")
    runs.stop(vpn, 4)
    runCurrent()
    assertThat(vpn.events.takeLast(3)).containsExactly("exit", "stop", "release 4")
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
    assertThat(vpn.restartRequested).isTrue()
    assertThat(vpn.events).containsExactly("start", "enter", "start", "exit", "enter")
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
      assertThat(owner.restartRequested).isFalse()
      assertThat(owner.events).containsExactly("start", "enter")
      gate.complete(Unit)
      runCurrent()
    }
  }

  @Test
  fun stickyRestartRequiresAnOutstandingRequestAndCannotReplaceProxyMode() = runTest {
    val runs = ServiceRuns(backgroundScope)
    assertThat(runs.restore(vpn, 1, requested = false)).isFalse()
    assertThat(vpn.events).containsExactly("release 1")
    assertThat(runs.restore(vpn, 2, requested = true)).isTrue()
    assertThat(runs.restore(vpn, 3, requested = true)).isTrue()
    val proxy = Owner()
    runs.start(proxy, 1)
    runCurrent()
    assertThat(runs.restore(vpn, 4, requested = true)).isFalse()
    assertThat(vpn.events)
      .containsExactly("release 1", "start", "enter", "release 3", "exit", "release 4")
    assertThat(proxy.events).containsExactly("start", "enter")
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
    assertThat(runs.restore(vpn, 3, requested = true)).isFalse()
    gate.complete(Unit)
    runCurrent()
    assertThat(vpn.events).containsExactly("start", "enter", "exit", "stop", "release 3")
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
    assertThat(vpn.events.count { it == "enter" }).isEqualTo(1)
    assertThat(vpn.events.count { it == "stop" }).isEqualTo(1)
    assertThat(vpn.events.filter { it.startsWith("release") }).containsExactly("release 4")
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
    assertThat(vpn.events).containsExactly("start", "enter", "release 10", "exit")
    assertThat(proxy.events).containsExactly("start", "enter")
    runs.destroy(proxy)
    runs.destroy(proxy)
    runCurrent()
    assertThat(proxy.events).containsExactly("start", "enter", "stop", "exit")
  }

  @Test
  fun idleStopDoesNotLaunchTheCore() = runTest {
    val runs = ServiceRuns(backgroundScope)
    runs.stop(vpn, 1)
    assertThat(vpn.events).containsExactly("release 1")
  }

  @Test
  fun failedRunPublishesItsReasonExactlyOnce() = runTest {
    val runs = ServiceRuns(backgroundScope)
    vpn.failure = "configuration error"
    runs.start(vpn, 1)
    runs.destroy(vpn)
    assertThat(vpn.events)
      .containsExactly("start", "enter", "exit", "configuration error", "release 1")
  }
}
