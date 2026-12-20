package com.github.kr328.clash.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewWrapper
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun SettingsScreenPreview() {
  SettingsScreen(
    onOpenAppSettings = {},
    onOpenNetworkSettings = {},
    onOpenOverrideSettings = {},
    onOpenCoreSettings = {},
  )
}
