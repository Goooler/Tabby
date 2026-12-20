package com.github.kr328.clash.core.concord

import android.content.ComponentCallbacks2
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@Suppress("DEPRECATION")
@OptIn(ExperimentalCoroutinesApi::class)
class MemoryPressureTest {
  @Test
  fun backgroundTrimsCheckSystemPressureOnceWithoutForcingRelease() = runTest {
    var checks = 0
    val memory = MemoryPressure { ++checks == 1 }
    val reports = mutableListOf<Int>()
    backgroundScope.launch { memory.collect { reports += it } }
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
    runCurrent()
    assertThat(checks).isEqualTo(0)
    repeat(10) { memory.trim(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) }
    runCurrent()
    assertThat(reports).containsExactly(2)
    advanceTimeBy(1001.milliseconds)
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
    runCurrent()
    memory.lowMemory()
    runCurrent()
    assertThat(reports).containsExactly(2, 1, 3)
    assertThat(checks).isEqualTo(2)
  }

  @Test
  fun hiddenAndUnknownAreIgnoredAndEscalationWins() = runTest {
    val memory = MemoryPressure()
    val reports = mutableListOf<Int>()
    backgroundScope.launch { memory.collect { reports += it } }
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
    memory.trim(999)
    runCurrent()
    assertThat(reports).isEmpty()
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)
    runCurrent()
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
    runCurrent()
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    runCurrent()
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
    memory.lowMemory()
    runCurrent()
    assertThat(reports).containsExactly(1, 2, 3)
    advanceTimeBy(1001.milliseconds)
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
    runCurrent()
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    runCurrent()
    assertThat(reports).containsExactly(1, 2, 3, 2, 3)
  }

  @Test
  fun coalescesDuringSlowCallAndReleasesStateWhenSessionEnds() = runTest {
    val gate = CompletableDeferred<Unit>()
    val memory = MemoryPressure()
    val reports = mutableListOf<Int>()
    val worker = backgroundScope.launch {
      memory.collect {
        reports += it
        gate.await()
      }
    }
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
    runCurrent()
    repeat(20) { memory.lowMemory() }
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
    runCurrent()
    assertThat(reports).containsExactly(1)
    gate.complete(Unit)
    runCurrent()
    assertThat(reports).containsExactly(1, 3)
    worker.cancelAndJoin()
    advanceTimeBy(1500.milliseconds)
    memory.lowMemory()
    val next = MemoryPressure()
    backgroundScope.launch { next.collect { reports += it } }
    next.trim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
    runCurrent()
    assertThat(reports).containsExactly(1, 3, 2)
  }
}
