package com.github.kr328.clash.service.clash.module

import com.github.kr328.clash.core.model.Traffic
import com.github.kr328.clash.core.model.TrafficSnapshot
import com.github.kr328.clash.service.StatusProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationUpdatesTest {
  private val running = StatusProvider.Profile("A")
  private val profiles = MutableStateFlow(running)
  private val interactive = MutableStateFlow(true)
  private val traffic = MutableStateFlow(TrafficSnapshot())
  private val posts = mutableListOf<Pair<StatusProvider.Profile, TrafficSnapshot?>>()
  private val updates = notificationUpdates(profiles, interactive, traffic).onEach { posts += it }

  @Test
  fun screenOffPausesTrafficAndWakeReplaysOnlyLatestSample() = runTest {
    updates.launchIn(backgroundScope)
    runCurrent()
    val first = TrafficSnapshot(Traffic(1, 2), Traffic(10, 20))
    traffic.value = first
    runCurrent()
    interactive.value = false
    runCurrent()
    repeat(3) {
      traffic.value = TrafficSnapshot(Traffic(0), Traffic(11L + it, 21L + it))
      runCurrent()
    }
    assertEquals(listOf(running to TrafficSnapshot(), running to first), posts)
    interactive.value = true
    runCurrent()
    assertEquals(3, posts.size)
    assertEquals(running to traffic.value, posts.last())
    traffic.value = traffic.value.copy()
    runCurrent()
    assertEquals(3, posts.size)
  }

  @Test
  fun blockedAndRecoveredProfilesPublishEvenWhileAsleep() = runTest {
    interactive.value = false
    updates.launchIn(backgroundScope)
    runCurrent()
    val blocked = StatusProvider.Profile(blocked = true)
    profiles.value = blocked
    runCurrent()
    traffic.value = TrafficSnapshot(Traffic(7))
    interactive.value = true
    runCurrent()
    interactive.value = false
    runCurrent()
    assertEquals(listOf(running to TrafficSnapshot(), blocked to null), posts)
    val next = StatusProvider.Profile("B")
    profiles.value = next
    runCurrent()
    assertEquals(next to traffic.value, posts.last())
  }
}
