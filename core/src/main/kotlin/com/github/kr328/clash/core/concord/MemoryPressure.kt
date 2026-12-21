package com.github.kr328.clash.core.concord

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.os.Build
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.util.application
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// API 34–37 omits the running trim levels and onLowMemory. Check once per coalesced
// background trim to distinguish backgrounding from system-wide pressure.
private fun systemLowMemory(): Boolean {
  if (Build.VERSION.SDK_INT !in 34..37) return false
  return try {
    val manager = application.getSystemService(ActivityManager::class.java) ?: return false
    val info = ActivityManager.MemoryInfo()
    manager.getMemoryInfo(info)
    info.lowMemory
  } catch (e: RuntimeException) {
    Logger.w("Cannot read system memory pressure", e)
    false
  }
}

// Concord holds host pressure for 60 seconds. Never lower a pending signal
// or request an explicit purge just because the last activity became hidden.
internal class MemoryPressure(private val isLowMemory: () -> Boolean = ::systemLowMemory) {
  private val pending = MutableStateFlow(0)

  @Suppress("DEPRECATION")
  fun trim(level: Int) {
    val pressure =
      when (level) {
        ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE,
        ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> 1
        ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
        ComponentCallbacks2.TRIM_MEMORY_MODERATE -> 2
        ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
        ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> 3
        else -> return
      }
    pending.update { maxOf(it, pressure) }
  }

  fun lowMemory() {
    pending.value = 3
  }

  suspend fun collect(report: suspend (Int) -> Unit) {
    while (true) {
      val level = pending.first { it > 0 }
      try {
        report(if (level == 1 && isLowMemory()) 2 else level)
      } catch (e: IOException) {
        Logger.w("Concord memory pressure update failed", e)
      }
      // Coalesce duplicates during the RPC and for one second after it.
      // Escalation interrupts the wait and survives a concurrent reset.
      withTimeoutOrNull(1.seconds) { pending.first { it > level } }
      pending.compareAndSet(level, 0)
    }
  }
}

internal suspend fun ConcordClient.reportPressure(level: Int) {
  call("core.setPressure", buildJsonObject { put("level", level) })
  // Manual release trims pools and free heap while preserving active outbound sessions.
  if (level == 3) call("core.releaseMemory")
  Logger.d("Concord memory pressure level=$level")
}
