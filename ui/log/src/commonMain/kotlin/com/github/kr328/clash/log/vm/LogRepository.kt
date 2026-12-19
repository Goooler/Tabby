package com.github.kr328.clash.log.vm

import com.github.kr328.clash.log.model.LogEntry
import com.github.kr328.clash.log.model.LogFile

internal interface LogRepository {
  suspend fun list(): List<LogFile>

  suspend fun deleteAll()

  suspend fun delete(file: LogFile)

  suspend fun read(file: LogFile): List<LogEntry>

  suspend fun export(
    file: LogFile,
    messages: List<LogEntry>,
    destination: String,
    onProgress: (Int) -> Unit,
  )
}

internal interface LogCapture {
  suspend fun start()

  suspend fun snapshot(full: Boolean): List<LogEntry>?

  fun stop()

  fun disconnect()
}
