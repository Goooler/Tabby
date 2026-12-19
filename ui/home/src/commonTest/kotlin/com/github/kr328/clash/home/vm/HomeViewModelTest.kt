package com.github.kr328.clash.home.vm

import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
  private lateinit var dependencies: TestHomeDependencies
  private lateinit var viewModel: HomeViewModel

  @BeforeTest
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
    dependencies = TestHomeDependencies()
    viewModel = HomeViewModel(dependencies)
  }

  @AfterTest
  fun tearDown() {
    viewModel.viewModelScope.cancel()
    Dispatchers.resetMain()
  }

  @Test
  fun uiState_whenServiceStartsBeforeProfileLoaded_thenHideMode() = runTest {
    dependencies.apply {
      coreRunning.value = true
      profileLoaded.value = false
      mode = "Rule Mode"
    }

    dependencies.eventsFlow.emit(RuntimeChange())

    assertThat(viewModel.uiState.value.mode).isNull()
    assertThat(dependencies.queryModeCalls).isEqualTo(0)

    dependencies.mode = "Global Mode"
    dependencies.profileLoaded.value = true

    assertThat(viewModel.uiState.value.mode).isEqualTo("Global Mode")
    assertThat(dependencies.queryModeCalls).isEqualTo(1)
  }

  @Test
  fun uiState_whenProfileLoadedStateIsAlreadyTrue_thenShowMode() = runTest {
    dependencies.apply {
      coreRunning.value = true
      profileLoaded.value = true
      mode = "Global Mode"
    }

    viewModel.fetch()

    assertThat(viewModel.uiState.value.mode).isEqualTo("Global Mode")
  }

  @Test
  fun uiState_whenProfileLoadedEventIsReceived_thenRefreshMode() = runTest {
    dependencies.apply {
      coreRunning.value = true
      profileLoaded.value = true
      mode = "Rule Mode"
    }

    viewModel.fetch()
    assertThat(viewModel.uiState.value.mode).isEqualTo("Rule Mode")

    dependencies.mode = "Global Mode"
    dependencies.eventsFlow.emit(RuntimeChange())

    assertThat(viewModel.uiState.value.mode).isEqualTo("Global Mode")
  }

  @Test
  fun profileWarningsFollowLoadedProfile() = runTest {
    dependencies.coreRunning.value = true
    dependencies.configuration = ProfileWarnings(ignoredSettings = listOf("external-ui"))
    dependencies.profileLoaded.value = true
    assertThat(viewModel.uiState.value.configuration.hasWarnings).isEqualTo(true)
    dependencies.profileLoaded.value = false
    assertThat(viewModel.uiState.value.configuration.hasWarnings).isEqualTo(false)
  }

  @Test
  fun toggleStatus_whenToggled_thenTransitionStateIsCorrect() = runTest {
    // Initial state: not running, not transitioning
    assertThat(viewModel.coreRunning.value).isEqualTo(false)
    assertThat(viewModel.uiState.value.isTransitioning).isEqualTo(false)

    // Act: Click toggle to start
    viewModel.toggleStatus()

    // Assert: transitions to true
    assertThat(viewModel.uiState.value.isTransitioning).isEqualTo(true)

    // Act: proxy service starts
    dependencies.coreRunning.value = true

    // Assert: transitions to false
    assertThat(viewModel.uiState.value.isTransitioning).isEqualTo(false)

    // Act: Click toggle to stop
    viewModel.toggleStatus()

    // Assert: transitions to true
    assertThat(viewModel.uiState.value.isTransitioning).isEqualTo(true)

    // Act: proxy service stops
    dependencies.coreRunning.value = false

    // Assert: transitions to false
    assertThat(viewModel.uiState.value.isTransitioning).isEqualTo(false)
  }

  @Test
  fun toggleStatus_whenToggledAndScreenRefreshes_thenTransitionStateIsRetained() = runTest {
    // Act: Click toggle to start
    viewModel.toggleStatus()

    // Assert: transitions to true
    assertThat(viewModel.uiState.value.isTransitioning).isEqualTo(true)

    // Act: fetch is triggered again (e.g. screen resumes)
    viewModel.fetch()

    // Assert: transition state is retained, not cleared
    assertThat(viewModel.uiState.value.isTransitioning).isEqualTo(true)

    // Act: proxy service starts
    dependencies.coreRunning.value = true

    // Assert: transitions to false
    assertThat(viewModel.uiState.value.isTransitioning).isEqualTo(false)
  }

  @Test
  fun blockedVpnCanBeStoppedWithoutAnActiveProfile() = runTest {
    dependencies.coreRunning.value = true
    dependencies.trafficBlocked.value = true
    assertThat(viewModel.trafficBlocked.value).isEqualTo(true)
    assertThat(viewModel.uiState.value.mode).isNull()
    viewModel.toggleStatus()
    assertThat(dependencies.stopCalls).isEqualTo(1)
  }

  @Test
  fun trafficPolling_whenResumedAndPaused_startsAndStops() = runTest {
    dependencies.coreRunning.value = true

    viewModel.resume()
    viewModel.resume()
    advanceTimeBy(2100)
    assertThat(dependencies.trafficQueries).isEqualTo(2)
    dependencies.trafficBlocked.value = true
    advanceTimeBy(1100)
    assertThat(dependencies.trafficQueries).isEqualTo(2)
    viewModel.pause()
    dependencies.trafficBlocked.value = false
    advanceTimeBy(1100)
    assertThat(dependencies.trafficQueries).isEqualTo(2)
  }

  @Test
  fun startRequiresAnImportedProfile() = runTest {
    dependencies.imported = false
    val event = async(UnconfinedTestDispatcher(testScheduler)) { viewModel.eventState.first() }
    viewModel.toggleStatus()
    assertThat(event.await()).isEqualTo(HomeViewModel.EventState.ShowNoProfileMessage)
    assertThat(viewModel.uiState.value.isTransitioning).isEqualTo(false)
  }

  @Test
  fun cancelledStartAllowsRetry() = runTest {
    repeat(2) {
      val event = async(UnconfinedTestDispatcher(testScheduler)) { viewModel.eventState.first() }
      viewModel.toggleStatus()
      assertThat(event.await()).isEqualTo(HomeViewModel.EventState.StartService)
      viewModel.onStartCancelled()
      assertThat(viewModel.uiState.value.isTransitioning).isEqualTo(false)
    }
  }

  private class TestHomeDependencies : HomeViewModel.Dependencies {
    override val coreRunning = MutableStateFlow(false)
    override val trafficBlocked = MutableStateFlow(false)
    override val profileLoaded = MutableStateFlow(false)
    val eventsFlow = MutableSharedFlow<RuntimeChange>(extraBufferCapacity = 16)
    override val events: Flow<RuntimeChange> = eventsFlow

    var mode: String = "Rule Mode"
    var queryModeCalls = 0

    override suspend fun queryActiveProfileName(): String = "Profile"

    var imported = true

    override suspend fun hasImportedActiveProfile(): Boolean = imported

    override suspend fun queryModeText(): String {
      queryModeCalls += 1
      return mode
    }

    var configuration = ProfileWarnings()

    override suspend fun queryConfiguration() = configuration

    override suspend fun queryHasProviders(): Boolean = true

    var trafficQueries = 0

    override suspend fun queryTrafficTotal(): String {
      trafficQueries++
      return "1 KB"
    }

    var stopCalls = 0

    override fun stopProxyService() {
      stopCalls++
    }
  }
}
