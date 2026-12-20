package com.github.kr328.clash.log.vm

import android.app.Application
import androidx.core.net.toUri
import com.github.kr328.clash.glue.util.format
import com.github.kr328.clash.glue.util.logsDir
import com.github.kr328.clash.log.model.LogEntry
import com.github.kr328.clash.log.model.LogFile
import com.github.kr328.clash.log.model.parseLogs
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class AndroidLogRepository(private val application: Application) : LogRepository {
  override suspend fun list() =
    withContext(Dispatchers.IO) {
      application.logsDir.listFiles().orEmpty().mapNotNull { LogFile.parse(it.name) }
    }

  override suspend fun deleteAll() {
    withContext(Dispatchers.IO) { application.logsDir.deleteRecursively() }
  }

  override suspend fun delete(file: LogFile) {
    withContext(Dispatchers.IO) { application.logsDir.resolve(file.fileName).delete() }
  }

  override suspend fun read(file: LogFile) =
    withContext(Dispatchers.IO) {
      application.logsDir.resolve(file.fileName).useLines { it.parseLogs() }
    }

  override suspend fun export(
    file: LogFile,
    messages: List<LogEntry>,
    destination: String,
    onProgress: (Int) -> Unit,
  ) =
    withContext(Dispatchers.IO) {
      checkNotNull(application.contentResolver.openOutputStream(destination.toUri()))
        .bufferedWriter()
        .use { writer ->
          writer.appendLine("# Capture on ${Date(file.created).format(application)}")
          messages.forEachIndexed { index, message ->
            writer.appendLine(
              message.exportLine(Date(message.time).format(application, includeDate = false)),
            )
            onProgress(index + 1)
          }
        }
    }
}
