package com.github.kr328.clash.log.vm

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.util.intent
import com.github.kr328.clash.core.model.LogLevel
import com.github.kr328.clash.log.LogcatService
import com.github.kr328.clash.log.model.LogEntry
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine

internal class AndroidLogCapture(private val application: Application) : LogCapture {
  private var conn: ServiceConnection? = null
  private var logcat: LogcatService? = null

  override suspend fun start() {
    application.startForegroundService(LogcatService::class.intent)
    logcat = bindLogcatService()
  }

  override fun stop() {
    application.stopService(LogcatService::class.intent)
  }

  override suspend fun snapshot(full: Boolean) =
    logcat?.snapshot(full)?.messages?.map {
      LogEntry(LogLevel.valueOf(it.level.name), it.message, it.time.time)
    }

  private suspend fun bindLogcatService(): LogcatService {
    return suspendCancellableCoroutine { continuation ->
      val connection =
        object : ServiceConnection {
          override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder =
              service
                ?: run {
                  if (!continuation.isActive) {
                    runCatching { application.unbindService(this) }
                      .onFailure { e -> Logger.e("Unbind logcat service failed: ${e.message}", e) }
                    if (conn === this) {
                      conn = null
                    }
                    return
                  }
                  runCatching {
                    continuation.resumeWithException(
                      IllegalStateException("Logcat service returned a null binder"),
                    )
                  }
                    .onFailure {
                      Logger.e("Resume bind failure: ${it.message}", it)
                      runCatching { application.unbindService(this) }
                        .onFailure { e ->
                          Logger.e("Unbind logcat service failed: ${e.message}", e)
                        }
                      if (conn === this) {
                        conn = null
                      }
                    }
                  return
                }
            val logcatService = binder.queryLocalInterface("") as LogcatService

            if (!continuation.isActive) {
              runCatching { application.unbindService(this) }
                .onFailure { e -> Logger.e("Unbind logcat service failed: ${e.message}", e) }
              if (conn === this) {
                conn = null
              }
              return
            }

            runCatching { continuation.resume(logcatService) }
              .onFailure {
                Logger.e("Resume logcat continuation failed: ${it.message}", it)
                runCatching { application.unbindService(this) }
                  .onFailure { e -> Logger.e("Unbind logcat service failed: ${e.message}", e) }
                if (conn === this) {
                  conn = null
                }
              }
          }

          override fun onServiceDisconnected(name: ComponentName?) {
            if (conn === this) {
              conn = null
            }
            logcat = null
          }
        }

      conn = connection

      val bound =
        application.bindService(LogcatService::class.intent, connection, Context.BIND_AUTO_CREATE)

      if (!bound) {
        conn = null
        continuation.resumeWithException(IllegalStateException("Failed to bind logcat service"))
        return@suspendCancellableCoroutine
      }

      continuation.invokeOnCancellation {
        runCatching { application.unbindService(connection) }
          .onFailure { e -> Logger.e("Unbind canceled logcat service failed: ${e.message}", e) }

        if (conn === connection) {
          conn = null
        }
      }
    }
  }

  override fun disconnect() {
    conn?.let { connection ->
      runCatching { application.unbindService(connection) }
        .onFailure { e -> Logger.e("Unbind logcat service failed: ${e.message}", e) }
    }
    conn = null
    logcat = null
  }
}
