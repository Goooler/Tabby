package com.github.kr328.clash.log.vm

import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.github.kr328.clash.core.model.LogLevel
import com.github.kr328.clash.log.model.LogEntry
import com.github.kr328.clash.log.model.LogFile
import com.github.kr328.clash.log.model.parseLogs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class LogcatTest {
  private val entry = LogEntry(LogLevel.Info, "test: message", 42)
  private val snapshots = mutableListOf<Boolean>()
  private lateinit var vm: LogcatViewModel
  private val capture =
    object : LogCapture {
      override suspend fun start() = Unit

      override fun stop() = Unit

      override fun disconnect() = Unit

      override suspend fun snapshot(full: Boolean): List<LogEntry> {
        snapshots += full
        return listOf(entry)
      }
    }
  private val repository =
    object : LogRepository {
      override suspend fun list() = emptyList<LogFile>()

      override suspend fun read(file: LogFile) = listOf(entry)

      override suspend fun deleteAll() = Unit

      override suspend fun delete(file: LogFile) = Unit

      override suspend fun export(
        file: LogFile,
        messages: List<LogEntry>,
        destination: String,
        onProgress: (Int) -> Unit,
      ) {
        onProgress(1)
        assertThat(vm.uiState.value.exportProgress.progress).isEqualTo(1)
        error("write failed")
      }
    }

  @BeforeTest
  fun setup() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
    vm = LogcatViewModel(repository, capture)
  }

  @AfterTest
  fun cleanup() {
    vm.viewModelScope.cancel()
    Dispatchers.resetMain()
  }

  @Test
  fun parseAndExportRetainMessageAndTime() {
    val messages = sequenceOf("# header", "42:Info:test: message", "continuation").parseLogs()
    assertThat(messages).isEqualTo(listOf(entry, LogEntry(LogLevel.Warning, "continuation", 42)))
    assertThat(entry.exportLine("01:02:03.000")).isEqualTo("01:02:03.000    Info: test: message")
  }

  @Test
  fun rejectMalformedFileBeforeCollectionStarts() = runTest {
    assertThat(LogFile.parse("clash-15Xlog")).isNull()
    vm.init("../clash-1.log")
    assertThat(vm.eventState.first()).isEqualTo(LogcatViewModel.EventState.InvalidFile)
  }

  @Test
  fun pausedCaptureStopsFetchingSnapshots() = runTest {
    vm.init(null)
    vm.resumePolling()
    advanceTimeBy(600)
    vm.pausePolling()
    advanceTimeBy(1000)
    assertThat(snapshots).isEqualTo(listOf(true, false))
    vm.resumePolling()
    advanceTimeBy(1)
    vm.pausePolling()
    assertThat(snapshots).isEqualTo(listOf(true, false, false))
  }

  @Test
  fun failedExportHidesProgressAndKeepsHistory() = runTest {
    vm.init("clash-42.log")
    vm.exportTo("output")
    assertThat(vm.eventState.first())
      .isEqualTo(LogcatViewModel.EventState.ShowMessage("write failed"))
    assertThat(vm.uiState.value.exportProgress.visible).isEqualTo(false)
    assertThat(vm.uiState.value.messages).isEqualTo(listOf(entry))
  }
}
