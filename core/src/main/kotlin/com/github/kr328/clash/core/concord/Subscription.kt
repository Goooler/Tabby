package com.github.kr328.clash.core.concord

import android.content.Context
import androidx.core.net.toUri
import com.github.kr328.clash.core.model.FetchStatus
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

internal fun subscriptionInfo(usage: String?, interval: String?): FetchStatus? {
  if (usage.isNullOrBlank() && interval.isNullOrBlank()) return null
  val fields =
    usage.orEmpty().split(';').associate {
      it.substringBefore('=').trim().lowercase() to
        it.substringAfter('=', "").trim().toLongOrNull()?.coerceAtLeast(0)
    }
  fun millis(value: Long?, unit: Long) =
    value?.takeIf { it in 1..Long.MAX_VALUE / unit }?.times(unit) ?: 0L
  return FetchStatus(
    FetchStatus.Action.SubscriptionInfo,
    emptyList(),
    -1,
    -1,
    fields["upload"] ?: 0,
    fields["download"] ?: 0,
    fields["total"] ?: 0,
    millis(fields["expire"], 1000),
    millis(interval?.trim()?.toLongOrNull(), 3600000),
  )
}

private val http by lazy { OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build() }

internal class Subscription(
  private val context: Context,
  private val report: (FetchStatus) -> Unit,
) {
  private val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName

  fun fetch(dir: File, url: String, force: Boolean) {
    val file = dir.resolve("config.yaml")
    if (!force && file.length() > 0) return
    val uri = url.toUri()
    report(FetchStatus(FetchStatus.Action.FetchConfiguration, listOf(uri.host.orEmpty()), -1, -1))
    when (uri.scheme?.lowercase()) {
      "content" ->
        checkNotNull(context.contentResolver.openInputStream(uri)).use { write(it, file) }
      "http",
      "https" -> download(url, file)?.let(report)
      else -> error("Unsupported profile source")
    }
  }

  fun providers(entries: List<ProviderFile>) {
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

  private fun download(
    url: String,
    file: File,
    headers: Map<String, List<String>> = emptyMap(),
  ): FetchStatus? {
    val request = Request.Builder().url(url).header("User-Agent", "Tabby/$version")
    headers.forEach { (key, values) ->
      request.removeHeader(key)
      values.forEach { request.addHeader(key, it) }
    }
    return http.newCall(request.build()).execute().use {
      check(it.isSuccessful) { "HTTP ${it.code} from ${it.request.url.host}" }
      write(it.body.byteStream(), file)
      subscriptionInfo(it.header("subscription-userinfo"), it.header("profile-update-interval"))
    }
  }

  private fun write(input: InputStream, file: File) {
    val parent = checkNotNull(file.parentFile)
    parent.mkdirs()
    val temp = File.createTempFile("download", ".tmp", parent)
    try {
      temp.outputStream().use { out ->
        check(input.copyTo(out) > 0) { "Empty profile or provider" }
      }
      check(temp.renameTo(file)) { "Cannot store ${file.name}" }
    } finally {
      temp.delete()
    }
  }
}
