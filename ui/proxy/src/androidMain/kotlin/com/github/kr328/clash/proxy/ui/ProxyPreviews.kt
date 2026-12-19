package com.github.kr328.clash.proxy.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.PreviewWrapper
import com.github.kr328.clash.common.name
import com.github.kr328.clash.common.proxy
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.RoutingMode
import com.github.kr328.clash.proxy.delay
import com.github.kr328.clash.proxy.vm.Proxy
import com.github.kr328.clash.proxy.vm.ProxyViewModel
import com.github.kr328.clash.proxy.vm.ProxyViewModel.SelectedProxy
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun ProxyMenuSheetContentPreview() {
  Column {
    ProxyMenuSheetContent(
      overrideMode = RoutingMode.Rule,
      excludeNotSelectable = true,
      proxyLine = 2,
      proxySort = ProxySort.Delay,
      onExcludeNotSelectableChanged = {},
      onProxyLineChanged = {},
      onProxySortChanged = {},
      onOverrideModeSelected = {},
    )
  }
}

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun ProxyContentPreview() {
  val groups = remember {
    listOf(
      ProxyViewModel.UiState.ProxyGroupUiState(
        selectable = true,
        sources =
          listOf(
            ProxyViewModel.UiState.ProxyItemSource(
              proxy =
                Proxy(
                  name = "auto",
                  title = "Auto",
                  subtitle = "",
                  type = "URLTest",
                  delay = 48,
                  isGroup = true,
                ),
              linkIndex = 1,
            ),
            ProxyViewModel.UiState.ProxyItemSource(
              proxy =
                Proxy(
                  name = "hk-01",
                  title = "Hong Kong 01",
                  subtitle = "BGP | 1.2x",
                  type = "Shadowsocks",
                  delay = 62,
                  isGroup = false,
                ),
              linkIndex = -1,
            ),
          ),
      ),
    )
  }

  ProxyContent(
    snackbarHostState = SnackbarHostState(),
    selectedProxies = listOf(SelectedProxy("auto"), SelectedProxy("hk-01")),
    uiState =
      ProxyViewModel.UiState(
        groupNames = listOf("Auto"),
        groups = groups,
        currentPage = 0,
        proxyLine = 2,
        excludeNotSelectable = false,
        proxySort = ProxySort.Delay,
        overrideMode = RoutingMode.Rule,
        initialPage = 0,
      ),
    onPageChanged = {},
    onUrlTest = {},
    onExcludeNotSelectableChanged = {},
    onProxyLineChanged = {},
    onProxySortChanged = {},
    onOverrideModeSelected = {},
    onProxySelected = { _, _ -> },
    onProxyDelayTest = { _, _ -> },
  )
}
