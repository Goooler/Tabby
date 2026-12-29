package com.github.kr328.clash.service.runtime.module

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import com.github.kr328.clash.core.model.Traffic
import com.github.kr328.clash.core.model.TrafficSnapshot
import com.github.kr328.clash.service.StatusProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationUpdatesTest {
  private val running = StatusProvider.Profile("A")
  private val profiles = MutableStateFlow(running)
  private val interactive = MutableStateFlow(true)
  private val notificationsEnabled = MutableStateFlow(true)
  private val traffic = MutableStateFlow(TrafficSnapshot())
  private val posts = mutableListOf<Pair<StatusProvider.Profile, TrafficSnapshot?>>()
  private val updates =
    notificationUpdates(profiles, interactive, traffic, notificationsEnabled).onEach { posts += it }

  @Test
  fun disabledNotificationsSkipTrafficAndReplayLatestStateOnGrant() = runTest {
    notificationsEnabled.value = false
    updates.launchIn(backgroundScope)
    runCurrent()
    assertThat(traffic.subscriptionCount.value).isEqualTo(0)
    profiles.value = StatusProvider.Profile(blocked = true)
    runCurrent()
    val next = StatusProvider.Profile("B")
    profiles.value = next
    traffic.value = TrafficSnapshot(Traffic(7))
    runCurrent()
    assertThat(posts).isEmpty()

    notificationsEnabled.value = true
    runCurrent()
    assertThat(traffic.subscriptionCount.value).isEqualTo(1)
    assertThat(posts).containsExactly(next to traffic.value)
  }

  @Test
  fun disablingNotificationsStopsTrafficUntilReenabled() = runTest {
    updates.launchIn(backgroundScope)
    runCurrent()
    notificationsEnabled.value = false
    runCurrent()
    assertThat(traffic.subscriptionCount.value).isEqualTo(0)
    traffic.value = TrafficSnapshot(Traffic(7))
    runCurrent()
    assertThat(posts).containsExactly(running to TrafficSnapshot())

    interactive.value = false
    val blocked = StatusProvider.Profile(blocked = true)
    profiles.value = blocked
    runCurrent()
    notificationsEnabled.value = true
    runCurrent()
    assertThat(posts).containsExactly(running to TrafficSnapshot(), blocked to null)
  }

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
    assertThat(posts).containsExactly(running to TrafficSnapshot(), running to first)
    interactive.value = true
    runCurrent()
    assertThat(posts).hasSize(3)
    assertThat(posts.last()).isEqualTo(running to traffic.value)
    traffic.value = traffic.value.copy()
    runCurrent()
    assertThat(posts).hasSize(3)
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
    assertThat(posts).containsExactly(running to TrafficSnapshot(), blocked to null)
    val next = StatusProvider.Profile("B")
    profiles.value = next
    runCurrent()
    assertThat(posts.last()).isEqualTo(next to traffic.value)
  }
}
