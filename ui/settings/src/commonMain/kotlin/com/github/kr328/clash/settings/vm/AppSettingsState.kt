package com.github.kr328.clash.settings.vm

import com.github.kr328.clash.core.model.DarkMode

internal data class AppSettingsState(
  val autoRestart: Boolean,
  val darkMode: DarkMode,
  val hideAppIcon: Boolean,
  val hideFromRecents: Boolean,
  val dynamicNotification: Boolean,
)
