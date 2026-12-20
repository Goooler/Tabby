package com.github.kr328.clash.core.concord

import co.touchlab.kermit.Logger
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal interface ConcordTransport : Closeable {
  val frames: Flow<ByteArray>

  fun send(message: ByteArray): Boolean
}

internal class RpcException(error: JsonObject) :
  IOException(error.getValue("message").jsonPrimitive.content) {
  val code = error.getValue("code").jsonPrimitive.int
  val data = error["data"]
}

internal sealed interface StreamUpdate {
  // A new snapshot replaces all prior state, including after resubscription.
  data class Snapshot(val value: JsonElement?) : StreamUpdate

  data class Batch(val data: JsonArray, val dropped: Long) : StreamUpdate
}

internal class ConcordClient(private val transport: ConcordTransport = NativeTransport()) :
  Closeable {
  private val nextId = AtomicLong()
  // Limit work before sending, while the native reply callback can still run without waiting.
  // Active streams have their own credit window and never hold a permit.
  private val requests = Semaphore(32)
  private val pending = mutableMapOf<Long, CompletableDeferred<JsonElement>>()
  private val streams = mutableMapOf<Long, Channel<JsonObject>>()
  private val disconnected = CompletableDeferred<IOException>()
  private var failure: IOException? = null
  private var maxMessage = Long.MAX_VALUE
  lateinit var clientVersion: String
    private set

  lateinit var serverVersion: String
    private set

  lateinit var home: File
    private set

  init {
    CoroutineScope(Dispatchers.Default).launch {
      try {
        transport.frames.collect { frame ->
          receive(
            Json.parseToJsonElement(frame.decodeToString(throwOnInvalidSequence = true)).jsonObject,
          )
        }
        shutdown(IOException("Concord disconnected"))
      } catch (e: Exception) {
        shutdown(IOException("Concord session failed", e))
      }
    }
  }

  suspend fun hello(version: String): JsonObject {
    val hello =
      call(
          "core.hello",
          buildJsonObject {
            putJsonObject("protocol") {
              put("min", 1)
              put("max", 1)
            }
            putJsonObject("client") {
              put("name", "Tabby")
              put("version", version)
            }
          },
        )
        .jsonObject
    check(hello.getValue("protocol").jsonPrimitive.int == 1) { "Unsupported Concord protocol" }
    clientVersion = version
    serverVersion = hello.obj("server").text("version").orEmpty()
    maxMessage = hello.getValue("limits").jsonObject.getValue("maxMessage").jsonPrimitive.long
    return hello
  }

  suspend fun initialize(home: File, sdkInt: Int, version: String): JsonObject {
    val hello = hello(version)
    call(
      "core.init",
      buildJsonObject {
        put("home", home.absolutePath)
        put("sdkInt", sdkInt)
      },
    )
    this.home = home
    return hello
  }

  suspend fun whileConnected(block: suspend () -> Unit) = coroutineScope {
    val monitor = launch { throw disconnected.await() }
    try {
      block()
    } finally {
      monitor.cancel()
    }
  }

  suspend fun call(method: String, params: JsonObject = JsonObject(emptyMap())): JsonElement =
    request(nextId.incrementAndGet(), method, params)

  private suspend fun request(
    id: Long,
    method: String,
    params: JsonObject,
    cancelAfter: Job? = null,
  ): JsonElement = requests.withPermit {
    currentCoroutineContext().ensureActive()
    val reply = CompletableDeferred<JsonElement>()
    synchronized(this) {
      failure?.let { throw it }
      pending[id] = reply
    }
    try {
      send(method, params, id)
      // An uncorrelated error cannot tell us which call, if any, will never get a reply.
      withTimeoutOrNull(2.minutes) { reply.await() }
        ?: run {
          cancel(id, cancelAfter)
          throw IOException("Concord request timed out: $method")
        }
    } catch (e: CancellationException) {
      cancel(id, cancelAfter)
      throw e
    } finally {
      synchronized(this) { pending.remove(id) }
    }
  }

  fun watch(
    method: String,
    params: JsonObject = JsonObject(emptyMap()),
    cancelAfter: Job? = null,
  ): Flow<StreamUpdate> = flow {
    // Register the sub before granting credit. A resync may follow the last batch on the same
    // credit.
    val options = JsonObject(params + ("credit" to JsonPrimitive(0)))
    while (true) {
      val id = nextId.incrementAndGet()
      val result = request(id, method, options, cancelAfter).jsonObject
      val sub = result.getValue("sub").jsonPrimitive.long
      val events = Channel<JsonObject>(2)
      synchronized(this@ConcordClient) {
        failure?.let { throw it }
        streams[sub] = events
      }
      var resync = false
      try {
        emit(StreamUpdate.Snapshot(result["snapshot"]))
        var expected = 1L
        while (true) {
          send(
            "$/credit",
            buildJsonObject {
              put("sub", sub)
              put("n", 1)
            },
          )
          val batch = events.receive()
          if (
            batch["resync"]?.jsonPrimitive?.booleanOrNull == true ||
              batch.getValue("seq").jsonPrimitive.long != expected++
          ) {
            resync = true
            break
          }
          emit(
            StreamUpdate.Batch(
              batch.getValue("data").jsonArray,
              batch["dropped"]?.jsonPrimitive?.long ?: 0,
            ),
          )
        }
      } finally {
        synchronized(this@ConcordClient) { streams.remove(sub) }
        cancel(id, if (resync) null else cancelAfter)
      }
    }
  }

  private fun cancel(id: Long, after: Job? = null) {
    if (after != null) {
      // Completion handlers run after finally blocks, including on parent cancellation.
      after.invokeOnCompletion { cancel(id) }
      return
    }
    // Concord cancels by original request id, including streams that already returned a sub.
    if (synchronized(this) { failure == null }) {
      try {
        send("$/cancel", buildJsonObject { put("id", id) })
      } catch (_: IOException) {
        // The transport already disconnected.
      }
    }
  }

  private fun send(method: String, params: JsonObject, id: Long? = null) {
    val frame = buildJsonObject {
      put("jsonrpc", "2.0")
      if (id != null) put("id", id)
      put("method", method)
      put("params", params)
    }
      .toString()
      .encodeToByteArray()
    require(frame.size <= maxMessage) { "Concord request too large" }
    if (!transport.send(frame)) {
      val error = IOException("Concord send failed")
      shutdown(error)
      throw error
    }
  }

  private fun receive(frame: JsonObject) {
    require(frame.getValue("jsonrpc").jsonPrimitive.content == "2.0")
    val method = frame["method"]?.jsonPrimitive?.content
    if (method != null) {
      if (method == "$/event") {
        val params = frame.getValue("params").jsonObject
        val sub = params.getValue("sub").jsonPrimitive.long
        val events = synchronized(this) { streams[sub] } ?: return
        check(events.trySend(params).isSuccess) { "Concord exceeded stream credit" }
      }
      return
    }
    val error = frame["error"]
    if (frame["id"] == JsonNull && error is JsonObject) {
      // A refusal before admission has no request ID. Never log the payload or guess a caller.
      Logger.w("Concord returned an error without a request ID")
      return
    }
    val id = frame.getValue("id").jsonPrimitive.long
    val reply = synchronized(this) { pending[id] } ?: return
    if (error != null) reply.completeExceptionally(RpcException(error.jsonObject))
    else reply.complete(frame.getValue("result"))
  }

  private fun shutdown(cause: IOException) {
    val (requests, subscriptions) =
      synchronized(this) {
        if (failure != null) return
        failure = cause
        val outstanding = pending.values.toList() to streams.values.toList()
        pending.clear()
        streams.clear()
        outstanding
      }
    disconnected.complete(cause)
    transport.close()
    requests.forEach { it.completeExceptionally(cause) }
    subscriptions.forEach { it.close(cause) }
  }

  override fun close() {
    shutdown(IOException("Concord session closed"))
  }
}
