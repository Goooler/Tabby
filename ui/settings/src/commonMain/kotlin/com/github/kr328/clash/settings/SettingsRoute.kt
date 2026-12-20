package com.github.kr328.clash.settings

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

sealed interface SettingsRoute : NavKey {
  @Serializable data object Root : SettingsRoute
}

@Serializable internal data object AppSettings : SettingsRoute

@Serializable internal data object NetworkSettings : SettingsRoute

@Serializable internal data object OverrideSettings : SettingsRoute

@Serializable internal data object CoreSettings : SettingsRoute

@Serializable internal data object AccessControl : SettingsRoute
