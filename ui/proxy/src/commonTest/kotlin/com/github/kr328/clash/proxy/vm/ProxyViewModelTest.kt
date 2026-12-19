package com.github.kr328.clash.proxy.vm

import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.RoutingMode
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class ProxyViewModelTest {
  private val pending = CompletableDeferred<ProxyGroup>()
  private var names = listOf("Main")
  private val repository =
    object : ProxyRepository {
      override val profileLoaded = emptyFlow<Unit>()
      override var proxyLine = 2
      override var proxySort = ProxySort.Default
      override var proxyExcludeNotSelectable = false
      override var proxyLastGroup = "Removed"

      override suspend fun groupNames() = names

      override suspend fun mode(): RoutingMode? = null

      override suspend fun setMode(mode: RoutingMode?) = Unit

      override suspend fun group(name: String, sort: ProxySort) = pending.await()

      override suspend fun select(group: String, name: String) = true

      override suspend fun healthCheck(group: String, name: String?) = Unit
    }

  @BeforeTest
  fun setup() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @AfterTest
  fun cleanup() {
    Dispatchers.resetMain()
  }

  private fun runProxyTest(block: suspend (ProxyViewModel) -> Unit) = runTest {
    val vm = ProxyViewModel(repository)
    try {
      block(vm)
    } finally {
      // A group reload can still be returning from Dispatchers.Default when the test ends.
      vm.viewModelScope.coroutineContext.job.cancelAndJoin()
    }
  }

  @Test
  fun ignoreLateResultForRemovedGroup() = runProxyTest { vm ->
    vm.refresh()
    assertThat(vm.uiState.value.currentPage).isEqualTo(0)
    names = emptyList()
    vm.refresh()
    pending.complete(ProxyGroup(true, emptyList(), "previous"))
    assertThat(vm.selectedProxies.value.isEmpty()).isEqualTo(true)
    assertThat(vm.uiState.value.groups.isEmpty()).isEqualTo(true)
  }

  @Test
  fun lateGroupSnapshotDoesNotReplaceNewSelection() = runProxyTest { vm ->
    vm.refresh()
    vm.onPageChanged(0)
    vm.onPageChanged(1)
    assertThat(vm.uiState.value.currentPage).isEqualTo(0)
    vm.onProxySelected(0, "Tokyo")
    pending.complete(ProxyGroup(true, emptyList(), "previous"))
    vm.uiState.first { it.groups.single().selectable }
    assertThat(vm.selectedProxies.value.single().name).isEqualTo("Tokyo")
    assertThat(repository.proxyLastGroup).isEqualTo("Main")
  }
}
