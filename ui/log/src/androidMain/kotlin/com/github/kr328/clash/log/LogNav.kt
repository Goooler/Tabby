package com.github.kr328.clash.log

import androidx.compose.runtime.remember
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import com.github.kr328.clash.log.ui.LogcatScreen
import com.github.kr328.clash.log.ui.LogsScreen
import com.github.kr328.clash.ui.nav.TabbyNavDisplay
import com.github.kr328.clash.ui.nav.addIfNotLast

fun EntryProviderScope<NavKey>.logsEntries() {
  entry<LogRoute.Root> {
    val initial = remember { if (LogcatService.running.value) Logcat() else Logs }
    val backStack = rememberNavBackStack(initial)
    TabbyNavDisplay(
      backStack = backStack,
      entryProvider =
        entryProvider {
          entry<Logs> {
            LogsScreen(
              onStartLogcat = {
                backStack.removeLastOrNull()
                backStack.addIfNotLast(Logcat())
              },
              onOpenFile = { file -> backStack.addIfNotLast(Logcat(file.fileName)) },
            )
          }
          entry<Logcat> { key ->
            LogcatScreen(
              fileName = key.fileName,
              onOpenLogs = {
                backStack.removeLastOrNull()
                backStack.addIfNotLast(Logs)
              },
              onInvalidFile = { backStack.removeLastOrNull() },
              onClose = { backStack.removeLastOrNull() },
            )
          }
        },
    )
  }
}
