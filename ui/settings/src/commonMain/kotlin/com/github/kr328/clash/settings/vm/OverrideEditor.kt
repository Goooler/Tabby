package com.github.kr328.clash.settings.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.kr328.clash.settings.model.OverrideValues
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal interface OverrideRepository {
  suspend fun load(): OverrideValues

  suspend fun save(values: OverrideValues)

  suspend fun clear()
}

internal abstract class OverrideEditor(
  private val repository: OverrideRepository,
  private val scope: CoroutineScope,
) : ViewModel() {
  private var reset = false
  private var loaded = false
  protected val values = MutableStateFlow(OverrideValues())
  val configuration: StateFlow<OverrideValues> = values

  init {
    viewModelScope.launch {
      values.value = repository.load()
      loaded = true
    }
  }

  fun resetOverride() {
    reset = true
  }

  fun persist() {
    // The navigation entry can be disposed before the write finishes.
    if (reset) scope.launch { repository.clear() }
    else if (loaded) {
      val snapshot = values.value
      scope.launch { repository.save(snapshot) }
    }
  }
}
