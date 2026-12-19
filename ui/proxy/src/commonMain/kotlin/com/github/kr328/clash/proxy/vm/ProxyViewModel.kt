package com.github.kr328.clash.proxy.vm

import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.RoutingMode
import kotlin.jvm.JvmInline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal class ProxyViewModel(private val repository: ProxyRepository) : ViewModel() {
  private var fetchInitialStateJob: Job? = null
  private var initialized = false
  // Allow up to 10 concurrent group queries to avoid overwhelming the service
  private val reloadLock = Semaphore(10)

  val uiState: StateFlow<UiState>
    field = MutableStateFlow(UiState())

  val eventState: SharedFlow<EventState>
    field = MutableSharedFlow(extraBufferCapacity = 64)

  val selectedProxies: StateFlow<List<SelectedProxy>>
    field = MutableStateFlow(emptyList())

  init {
    uiState.update {
      it.copy(
        proxyLine = repository.proxyLine,
        excludeNotSelectable = repository.proxyExcludeNotSelectable,
        proxySort = repository.proxySort,
      )
    }

    viewModelScope.launch {
      repository.profileLoaded.collect {
        if (initialized && repository.groupNames() != uiState.value.groupNames) {
          eventState.tryEmit(EventState.ReLaunch)
        }
      }
    }
  }

  fun refresh() {
    fetchInitialStateJob?.cancel()
    fetchInitialStateJob = viewModelScope.launch { fetchInitialState() }
  }

  private suspend fun fetchInitialState() {
    val mode = repository.mode()
    val names = repository.groupNames()
    val preservedGroups =
      with(uiState.value) { groups.takeIf { groupNames == names && groups.size == names.size } }

    selectedProxies.value = List(names.size) { SelectedProxy("?") }

    val initialPage = names.indexOf(repository.proxyLastGroup).coerceAtLeast(0)
    val currentPage = initialPage.coerceAtMost((names.size - 1).coerceAtLeast(0))

    uiState.update {
      it.copy(
        overrideMode = mode,
        groupNames = names,
        groups = preservedGroups ?: List(names.size) { UiState.ProxyGroupUiState() },
        initialPage = initialPage,
        currentPage = currentPage,
      )
    }

    initialized = true
    reloadAll()
  }

  fun onPageChanged(index: Int) {
    val name = uiState.value.groupNames.getOrNull(index) ?: return
    uiState.update { it.copy(currentPage = index) }
    repository.proxyLastGroup = name
  }

  fun onExcludeNotSelectableChanged(enabled: Boolean) {
    repository.proxyExcludeNotSelectable = enabled
    uiState.update { it.copy(excludeNotSelectable = enabled) }
    eventState.tryEmit(EventState.ReLaunch)
  }

  fun onProxyLineChanged(line: Int) {
    repository.proxyLine = line
    uiState.update { it.copy(proxyLine = line) }
    // Increment refresh version on groups
    uiState.update { current ->
      current.copy(groups = current.groups.map { it.copy(refreshVersion = it.refreshVersion + 1) })
    }
    reloadAll()
  }

  fun onProxySortChanged(sort: ProxySort) {
    repository.proxySort = sort
    uiState.update { it.copy(proxySort = sort) }
    reloadAll()
  }

  fun onOverrideModeSelected(mode: RoutingMode?) {
    uiState.update { it.copy(overrideMode = mode) }
    eventState.tryEmit(EventState.ShowModeSwitchTips)
    viewModelScope.launch {
      repository.setMode(mode)
    }
  }

  fun onUrlTest(index: Int) {
    val names = uiState.value.groupNames
    if (names.isEmpty() || index !in names.indices) return

    updateGroupState(index) { it.copy(urlTesting = true) }

    viewModelScope.launch {
      repository.healthCheck(names[index])
      if (uiState.value.groupNames === names) reload(index)
    }
  }

  fun onProxySelected(index: Int, name: String) {
    val names = uiState.value.groupNames
    if (index !in names.indices) return

    viewModelScope.launch {
      val accepted = repository.select(names[index], name)
      if (uiState.value.groupNames !== names) return@launch
      if (!accepted) {
        reload(index)
        return@launch
      }
      selectedProxies.update { list ->
        list.toMutableList().apply { set(index, SelectedProxy(name)) }
      }
      // trigger refresh version to redraw
      updateGroupState(index) { it.copy(refreshVersion = it.refreshVersion + 1) }
    }
  }

  fun onProxyDelayTest(index: Int, name: String) {
    val names = uiState.value.groupNames
    if (index !in names.indices) return

    updateGroupState(index) {
      it.copy(delayTestingKeys = it.delayTestingKeys + name, refreshVersion = it.refreshVersion + 1)
    }

    viewModelScope.launch {
      try {
        repository.healthCheck(names[index], name)
        if (uiState.value.groupNames === names) reload(index)
      } finally {
        if (uiState.value.groupNames === names) {
          updateGroupState(index) {
            it.copy(
              delayTestingKeys = it.delayTestingKeys - name,
              refreshVersion = it.refreshVersion + 1,
            )
          }
        }
      }
    }
  }

  fun reloadAll() {
    val names = uiState.value.groupNames
    names.indices.forEach { idx -> reload(idx) }
  }

  private fun reload(index: Int) {
    viewModelScope.launch {
      val names = uiState.value.groupNames
      if (index !in names.indices) return@launch

      val sort = repository.proxySort
      val selection = selectedProxies.value[index]
      val group = reloadLock.withPermit { repository.group(names[index], sort) }

      if (uiState.value.groupNames !== names || repository.proxySort != sort) return@launch
      selectedProxies.update { list ->
        // A selection made while the query was in flight takes precedence over its snapshot.
        if (list[index] != selection) list
        else list.toMutableList().apply { set(index, SelectedProxy(group.now)) }
      }

      val sources =
        withContext(Dispatchers.Default) {
          val nameIndexMap = names.withIndex().associate { (index, name) -> name to index }
          group.proxies.map { proxy ->
            UiState.ProxyItemSource(
              proxy = proxy,
              linkIndex = if (proxy.isGroup) nameIndexMap[proxy.name] ?: -1 else -1,
            )
          }
        }

      if (uiState.value.groupNames !== names || repository.proxySort != sort) return@launch
      updateGroupState(index) {
        it.copy(
          selectable = group.selectable,
          urlTesting = false,
          sources = sources,
          delayTestingKeys =
            it.delayTestingKeys.intersect(sources.mapTo(mutableSetOf()) { s -> s.proxy.name }),
          refreshVersion = it.refreshVersion + 1,
        )
      }
    }
  }

  private fun updateGroupState(
    index: Int,
    transform: (UiState.ProxyGroupUiState) -> UiState.ProxyGroupUiState,
  ) {
    uiState.update { current ->
      if (index !in current.groups.indices) return@update current
      val newGroups = current.groups.toMutableList()
      newGroups[index] = transform(newGroups[index])
      current.copy(groups = newGroups)
    }
  }

  data class UiState(
    val groupNames: List<String> = emptyList(),
    val groups: List<ProxyGroupUiState> = emptyList(),
    val currentPage: Int = 0,
    val proxyLine: Int = 0,
    val excludeNotSelectable: Boolean = false,
    val proxySort: ProxySort = ProxySort.Default,
    val overrideMode: RoutingMode? = null,
    val initialPage: Int = 0,
  ) {
    data class ProxyGroupUiState(
      val selectable: Boolean = false,
      val urlTesting: Boolean = false,
      val sources: List<ProxyItemSource> = emptyList(),
      val delayTestingKeys: Set<String> = emptySet(),
      val refreshVersion: Int = 0,
    )

    data class ProxyItemSource(val proxy: Proxy, val linkIndex: Int) {
      fun toUiState(
        parentNow: SelectedProxy?,
        linkNow: SelectedProxy?,
        proxyLine: Int,
        selectedControl: Color,
        selectedBackground: Color,
        unselectedControl: Color,
        unselectedBackground: Color,
        delayTesting: Boolean,
      ): ProxyItemUiState {
        val selected = proxy.name == parentNow?.name
        val background =
          if (selected) {
            selectedBackground
          } else if (proxyLine == 1) {
            Color.Transparent
          } else {
            unselectedBackground
          }
        val controls = if (selected) selectedControl else unselectedControl
        val title = if (proxy.isGroup) proxy.name else proxy.title
        val subtitle =
          if (proxy.isGroup) {
            if (linkNow == null) {
              proxy.type
            } else {
              "${proxy.type}(${linkNow.name.ifEmpty { "*" }})"
            }
          } else {
            proxy.subtitle
          }
        val delayText =
          when {
            delayTesting -> "···"
            proxy.delay in 0..Short.MAX_VALUE -> proxy.delay.toString()
            else -> "--"
          }
        return ProxyItemUiState(
          key = proxy.name,
          title = title,
          subtitle = subtitle,
          delayText = delayText,
          delayTesting = delayTesting,
          selected = selected,
          background = background,
          controls = controls,
        )
      }
    }

    data class ProxyItemUiState(
      val key: String,
      val title: String,
      val subtitle: String,
      val delayText: String,
      val delayTesting: Boolean,
      val selected: Boolean,
      val background: Color,
      val controls: Color,
    )
  }

  @JvmInline value class SelectedProxy(val name: String)

  sealed interface EventState {
    data object ReLaunch : EventState

    data object ShowModeSwitchTips : EventState
  }
}
