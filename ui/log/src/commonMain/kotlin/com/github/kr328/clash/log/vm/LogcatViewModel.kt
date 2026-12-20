package com.github.kr328.clash.log.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.unknown
import com.github.kr328.clash.log.Res
import com.github.kr328.clash.log.file_exported
import com.github.kr328.clash.log.model.LogEntry
import com.github.kr328.clash.log.model.LogFile
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

internal class LogcatViewModel(
  private val repository: LogRepository,
  private val capture: LogCapture,
) : ViewModel() {
  private var currentFile: LogFile? = null
  private var initialized = false
  private val started = MutableStateFlow(false)
  private var initialSnapshot = true

  val uiState: StateFlow<UiState>
    field = MutableStateFlow(UiState())

  private val events = Channel<EventState>(Channel.BUFFERED)
  val eventState = events.receiveAsFlow()

  fun init(fileName: String?) {
    if (initialized) return
    initialized = true

    val file = fileName?.let(LogFile::parse)

    if (fileName != null && file == null) {
      events.trySend(EventState.InvalidFile)
      return
    }

    if (file != null) {
      currentFile = file
      uiState.update { it.copy(streaming = false) }
      loadLocalFile(file)
      return
    }

    uiState.update { it.copy(streaming = true) }
    startStreaming()
  }

  fun close() {
    val e =
      if (uiState.value.streaming) {
        capture.stop()
        EventState.OpenLogs
      } else {
        EventState.Close
      }
    events.trySend(e)
  }

  fun delete() {
    val file = currentFile ?: return

    viewModelScope.launch {
      repository.delete(file)
      events.trySend(EventState.Close)
    }
  }

  fun requestExport() {
    val file = currentFile ?: return
    events.trySend(EventState.RequestExport(file.fileName))
  }

  fun exportTo(uri: String?) {
    val file = currentFile ?: return
    if (uri == null) return

    viewModelScope.launch {
      val messages = uiState.value.messages

      val e =
        try {
          writeLogTo(messages, file, uri)
          EventState.ShowMessage(getString(Res.string.file_exported))
        } catch (ex: CancellationException) {
          throw ex
        } catch (ex: Exception) {
          Logger.e("Export log file failed: ${ex.message}", ex)
          EventState.ShowMessage(ex.message ?: getString(CommonRes.string.unknown))
        }
      events.trySend(e)
    }
  }

  fun resumePolling() {
    started.value = true
  }

  fun pausePolling() {
    started.value = false
  }

  override fun onCleared() {
    capture.disconnect()
  }

  private fun loadLocalFile(file: LogFile) {
    viewModelScope.launch {
      val messages =
        try {
          repository.read(file)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Logger.e("Fail to read log file ${file.fileName}: ${e.message}", e)
          events.trySend(EventState.InvalidFile)
          return@launch
        }

      uiState.update { it.copy(messages = messages) }
    }
  }

  private fun startStreaming() {
    viewModelScope.launch {
      try {
        capture.start()
        started.collectLatest { active ->
          if (!active) return@collectLatest
          while (isActive) {
            val snapshot = capture.snapshot(initialSnapshot)
            if (snapshot != null) {
              uiState.update { it.copy(messages = snapshot) }
              initialSnapshot = false
            }
            delay(500.milliseconds)
          }
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Logger.e("Log capture failed: ${e.message}", e)
        runCatching { capture.stop() }
          .onFailure { ex -> Logger.e("Stop logcat service failed: ${ex.message}", ex) }
        capture.disconnect()
        events.trySend(EventState.OpenLogs)
      }
    }
  }

  private suspend fun writeLogTo(messages: List<LogEntry>, file: LogFile, destination: String) {
    uiState.update { it.copy(exportProgress = ExportProgress(visible = true, max = messages.size)) }
    try {
      repository.export(file, messages, destination) { count ->
        uiState.update {
          it.copy(
            exportProgress = it.exportProgress.copy(isIndeterminate = false, progress = count),
          )
        }
      }
    } finally {
      uiState.update { it.copy(exportProgress = ExportProgress()) }
    }
  }

  data class UiState(
    val streaming: Boolean = true,
    val messages: List<LogEntry> = emptyList(),
    val exportProgress: ExportProgress = ExportProgress(),
  )

  data class ExportProgress(
    val visible: Boolean = false,
    val isIndeterminate: Boolean = true,
    val text: String? = null,
    val progress: Int = 0,
    val max: Int = 0,
  )

  sealed interface EventState {
    data object Close : EventState

    data object InvalidFile : EventState

    data object OpenLogs : EventState

    data class RequestExport(val fileName: String) : EventState

    data class ShowMessage(val message: String) : EventState
  }
}
