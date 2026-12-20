package com.github.kr328.clash.core.concord

import android.content.Context
import androidx.core.net.toUri
import com.github.kr328.clash.core.model.FetchStatus
import io.ktor.utils.io.jvm.javaio.copyTo
import java.io.File
import java.io.OutputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun subscriptionInfo(usage: String?, interval: String?): FetchStatus? {
  if (usage.isNullOrBlank() && interval.isNullOrBlank()) return null
  val fields =
    usage.orEmpty().split(';').associate {
      it.substringBefore('=').trim().lowercase() to
        it.substringAfter('=', "").trim().toLongOrNull()?.coerceAtLeast(0)
    }
  fun millis(value: Long?, unit: Duration): Long {
    val factor = unit.inWholeMilliseconds
    return value?.takeIf { it in 1..Long.MAX_VALUE / factor }?.times(factor) ?: 0L
  }
  return FetchStatus(
    FetchStatus.Action.SubscriptionInfo,
    emptyList(),
    -1,
    -1,
    fields["upload"] ?: 0,
    fields["download"] ?: 0,
    fields["total"] ?: 0,
    millis(fields["expire"], 1.seconds),
    millis(interval?.trim()?.toLongOrNull(), 1.hours),
  )
}

internal class Subscription(
  private val context: Context,
  private val report: (FetchStatus) -> Unit,
) {
  private val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName

  suspend fun fetch(dir: File, url: String, force: Boolean) {
    val file = dir.resolve("config.yaml")
    if (!force && file.length() > 0) return
    val uri = url.toUri()
    report(FetchStatus(FetchStatus.Action.FetchConfiguration, listOf(uri.host.orEmpty()), -1, -1))
    when (uri.scheme?.lowercase()) {
      "content" ->
        write(file) { out ->
          checkNotNull(context.contentResolver.openInputStream(uri)).use { it.copyTo(out) }
        }
      "http",
      "https" -> download(url, file)?.let(report)
      else -> error("Unsupported profile source")
    }
  }

  suspend fun providers(entries: List<ProviderFile>) {
    entries.forEachIndexed { index, entry ->
      report(
        FetchStatus(FetchStatus.Action.FetchProviders, listOf(entry.name), index, entries.size),
      )
      if (entry.url != null && entry.file.length() == 0L) {
        download(entry.url, entry.file, entry.headers)
      }
    }
    report(FetchStatus(FetchStatus.Action.Verifying, emptyList(), 65535, 65535))
  }

  private suspend fun download(
    url: String,
    file: File,
    headers: Map<String, List<String>> = emptyMap(),
  ): FetchStatus? {
    val responseHeaders =
      write(file) { out ->
        downloadSubscription(url, "Tabby/$version", headers) { channel ->
          channel.copyTo(out)
        }
      }
    return subscriptionInfo(
      responseHeaders["subscription-userinfo"],
      responseHeaders["profile-update-interval"],
    )
  }

  private suspend fun <T> write(file: File, transfer: suspend (OutputStream) -> T): T {
    val parent = checkNotNull(file.parentFile)
    parent.mkdirs()
    val temp = File.createTempFile("download", ".tmp", parent)
    try {
      val result = temp.outputStream().use { transfer(it) }
      currentCoroutineContext().ensureActive()
      check(temp.length() > 0) { "Empty profile or provider" }
      check(temp.renameTo(file)) { "Cannot store ${file.name}" }
      return result
    } finally {
      temp.delete()
    }
  }
}
