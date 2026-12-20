package com.github.kr328.clash.log.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.kr328.clash.log.model.LogFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal class LogsViewModel(private val repository: LogRepository) : ViewModel() {
  val logFiles: StateFlow<List<LogFile>>
    field = MutableStateFlow(emptyList<LogFile>())

  init {
    viewModelScope.launch { logFiles.value = repository.list() }
  }

  fun deleteAll() {
    viewModelScope.launch {
      repository.deleteAll()
      logFiles.value = repository.list()
    }
  }
}
