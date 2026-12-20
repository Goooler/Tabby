package com.github.kr328.clash.core.concord

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.request
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.io.IOException

private val client by lazy {
  HttpClient(CIO) {
    install(HttpTimeout) {
      requestTimeoutMillis = 1.minutes.inWholeMilliseconds
      connectTimeoutMillis = 10.seconds.inWholeMilliseconds
      socketTimeoutMillis = 10.seconds.inWholeMilliseconds
    }
    install(ContentEncoding) { gzip() }
  }
}

internal suspend fun downloadSubscription(
  url: String,
  userAgent: String,
  customHeaders: Map<String, List<String>>,
  consume: suspend (ByteReadChannel) -> Long,
): Headers =
  try {
    client
      .prepareGet(url) {
        headers.append(HttpHeaders.UserAgent, userAgent)
        customHeaders.forEach { (key, values) ->
          headers.remove(key)
          headers.appendAll(key, values)
        }
      }
      .execute { response ->
        check(response.status.isSuccess()) {
          "HTTP ${response.status.value} from ${response.request.url.host}"
        }
        val body = response.bodyAsChannel()
        val received = consume(body)
        body.closedCause?.let { throw it }
        // A streaming response can reach EOF without reporting a truncated body.
        response.contentLength()?.let { check(received == it) { "Incomplete profile or provider" } }
        response.headers
      }
  } catch (e: IOException) {
    // Ktor includes the full URL in timeout messages. Profile errors reach logs and notifications.
    val timedOut =
      generateSequence<Throwable>(e) { it.cause }
        .any {
          it is HttpRequestTimeoutException ||
            it is ConnectTimeoutException ||
            it is SocketTimeoutException
        }
    if (timedOut) throw IOException("Download timed out from ${Url(url).host}")
    throw e
  }
