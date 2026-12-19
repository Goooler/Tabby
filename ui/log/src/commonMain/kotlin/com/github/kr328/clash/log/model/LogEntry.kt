package com.github.kr328.clash.log.model

import com.github.kr328.clash.core.model.LogLevel

internal data class LogEntry(val level: LogLevel, val message: String, val time: Long) {
  fun exportLine(formattedTime: String) =
    "${formattedTime.padStart(12)} ${level.name.padStart(7)}: $message"
}

internal fun Sequence<String>.parseLogs(): List<LogEntry> {
  var lastTime = 0L
  return map { it.trim() }
    .filterNot { it.startsWith("#") }
    .map { line ->
      val parts = line.split(":", limit = 3)
      val time = parts[0].toLongOrNull()
      if (time != null) lastTime = time
      if (time != null && parts.size == 3) LogEntry(LogLevel.valueOf(parts[1]), parts[2], time)
      else LogEntry(LogLevel.Warning, line, lastTime)
    }
    .toList()
}
