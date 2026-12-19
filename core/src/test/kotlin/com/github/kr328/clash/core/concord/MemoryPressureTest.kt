package com.github.kr328.clash.core.concord

import android.content.ComponentCallbacks2
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
    assertEquals(0, checks)
    repeat(10) { memory.trim(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) }
    runCurrent()
    assertEquals(listOf(2), reports)
    advanceTimeBy(1001)
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
    runCurrent()
    memory.lowMemory()
    runCurrent()
    assertEquals(listOf(2, 1, 3), reports)
    assertEquals(2, checks)
  }

  @Test
  fun hiddenAndUnknownAreIgnoredAndEscalationWins() = runTest {
    val memory = MemoryPressure()
    val reports = mutableListOf<Int>()
    backgroundScope.launch { memory.collect { reports += it } }
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
    memory.trim(999)
    runCurrent()
    assertEquals(emptyList<Int>(), reports)
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)
    runCurrent()
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
    runCurrent()
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    runCurrent()
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
    memory.lowMemory()
    runCurrent()
    assertEquals(listOf(1, 2, 3), reports)
    advanceTimeBy(1001)
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_MODERATE)
    runCurrent()
    memory.trim(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    runCurrent()
    assertEquals(listOf(1, 2, 3, 2, 3), reports)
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
    assertEquals(listOf(1), reports)
    gate.complete(Unit)
    runCurrent()
    assertEquals(listOf(1, 3), reports)
    worker.cancelAndJoin()
    advanceTimeBy(1500)
    memory.lowMemory()
    val next = MemoryPressure()
    backgroundScope.launch { next.collect { reports += it } }
    next.trim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
    runCurrent()
    assertEquals(listOf(1, 3, 2), reports)
  }
}
