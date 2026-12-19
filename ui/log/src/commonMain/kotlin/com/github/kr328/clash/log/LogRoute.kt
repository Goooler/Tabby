package com.github.kr328.clash.log

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

sealed interface LogRoute : NavKey {
  @Serializable data object Root : LogRoute
}

@Serializable internal data object Logs : LogRoute

@Serializable internal data class Logcat(val fileName: String? = null) : LogRoute
