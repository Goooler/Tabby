package com.github.kr328.clash.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.PreviewWrapper
import com.github.kr328.clash.ui.theme.TabbyPreviews
import com.github.kr328.clash.ui.theme.TabbyThemeWrapper

@PreviewWrapper(TabbyThemeWrapper::class)
@TabbyPreviews
@Composable
private fun EditableTextSetScreenPreview() {
  EditableTextSetScreen(
    title = "sniff_http_ports",
    initialValues = setOf("80", "8080"),
    onDismiss = {},
    onApply = {},
  )
}
