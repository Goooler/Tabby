package com.github.kr328.clash.core.concord

import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Test

class ConcordClientTest {
  private class Transport : ConcordTransport {
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private val sent = Channel<JsonObject>(Channel.UNLIMITED)
    override val frames = incoming.receiveAsFlow()

    override fun send(message: ByteArray) =
      sent.trySend(Json.parseToJsonElement(message.decodeToString()).jsonObject).isSuccess

    suspend fun next(method: String): JsonObject {
      val frame = sent.receive()
      check(frame["jsonrpc"] == JsonPrimitive("2.0"))
      check(frame["method"] == JsonPrimitive(method)) { frame }
      return frame
    }

    fun receive(body: String) {
      incoming.trySend("""{"jsonrpc":"2.0",$body}""".encodeToByteArray()).getOrThrow()
    }

    override fun close() {
      incoming.close()
      sent.close()
    }
  }

  @Test
  fun uncorrelatedErrorsLeavePendingRequestsAndSessionIntact() = runBlocking {
    withTimeout(5000) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val request = async { client.call("config.general") }
        val id = wire.next("config.general").getValue("id")
        wire.receive(""""id":null,"error":{"code":-32000,"message":"payload_too_large"}""")
        wire.receive(""""id":$id,"result":true""")
        check(request.await() == JsonPrimitive(true))
        val next = async { client.call("engine.state") }
        val second = wire.next("engine.state").getValue("id")
        wire.receive(""""id":$second,"result":false""")
        check(next.await() == JsonPrimitive(false))
      }
    }
  }

  @Test
  fun missingReplyCancelsTheOriginalRequest() = runTest {
    val wire = Transport()
    ConcordClient(wire).use { client ->
      val lost = async { runCatching { client.call("config.general") }.exceptionOrNull() }
      val id = wire.next("config.general").getValue("id")
      check(lost.await() is IOException)
      check(wire.next("$/cancel").getValue("params").jsonObject["id"] == id)
    }
  }

  @Test
  fun nativeBurstPreservesFrameOrderUntilReceiverCloses() = runBlocking {
    val receiver = NativeReceiver()
    repeat(200) { check(receiver.deliver(byteArrayOf(it.toByte()))) }
    receiver.closed()
    check(!receiver.deliver(byteArrayOf()))
    repeat(200) { check(receiver.frames.receive().single() == it.toByte()) }
    check(receiver.frames.receiveCatching().isClosed)
  }

  @Test
  fun tunFaultsSurviveBatchesAndStreamResync() = runBlocking {
    withTimeout(5000) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val updates = async { client.watch("engine.state").take(3).toList() }
        val id = wire.next("engine.state").getValue("id")
        val ok = """{"state":"running","faults":[{"service":"dns"}]}"""
        val fault = """{"state":"running","faults":[{"service":"tun"}]}"""
        wire.receive(""""id":$id,"result":{"sub":1,"snapshot":$ok}""")
        wire.next("$/credit")
        wire.receive(""""method":"$/event","params":{"sub":1,"seq":1,"data":[$fault,$ok]}""")
        wire.next("$/credit")
        wire.receive(""""method":"$/event","params":{"sub":1,"seq":2,"resync":true}""")
        wire.next("$/cancel")
        val retry = wire.next("engine.state").getValue("id")
        wire.receive(""""id":$retry,"result":{"sub":2,"snapshot":$fault}""")
        check(updates.await().map { it.hasTunFault() } == listOf(false, true, true))
        check(wire.next("$/cancel").getValue("params").jsonObject["id"] == retry)
      }
    }
  }

  @Test
  fun deferOnlyTheFinalWatchCancellationUntilShutdownCompletes() = runBlocking {
    withTimeout(5000) {
      for (pending in listOf(true, false)) {
        val wire = Transport()
        ConcordClient(wire).use { client ->
          val lifetime = Job()
          val updates = async { client.watch("proxy.watch", cancelAfter = lifetime).collect {} }
          val first = wire.next("proxy.watch").getValue("id")
          wire.receive(""""id":$first,"result":{"sub":21,"snapshot":{}}""")
          wire.next("$/credit")
          wire.receive(""""method":"$/event","params":{"sub":21,"resync":true}""")
          check(wire.next("$/cancel").getValue("params").jsonObject["id"] == first)
          val last = wire.next("proxy.watch").getValue("id")
          if (!pending) {
            wire.receive(""""id":$last,"result":{"sub":22,"snapshot":{}}""")
            wire.next("$/credit")
          }
          updates.cancelAndJoin()
          val stop = async { client.call("engine.stop") }
          val id = wire.next("engine.stop").getValue("id")
          wire.receive(""""id":$id,"result":{}""")
          stop.await()
          lifetime.complete()
          check(wire.next("$/cancel").getValue("params").jsonObject["id"] == last)
        }
      }
    }
  }

  @Test
  fun outOfOrderRepliesAndErrors() = runBlocking {
    withTimeout(5000) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val first = async { runCatching { client.call("first") }.exceptionOrNull() }
        val second = async { client.call("second") }
        val a = wire.next("first").getValue("id")
        val b = wire.next("second").getValue("id")
        wire.receive(""""id":$b,"result":"猫🐈"""")
        wire.receive(
          """"id":$a,"error":{"code":-32602,"message":"bad","data":{"kind":"invalid_params"}}""",
        )
        check(second.await() == JsonPrimitive("猫🐈"))
        val error = first.await()
        check(error is RpcException && error.code == -32602 && error.message == "bad")
      }
    }
  }

  @Test
  fun cancellationDiscardsLateReplyAndDisconnectFailsPendingCalls() = runBlocking {
    withTimeout(5000) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val call = async { client.call("cancelled") }
        val id = wire.next("cancelled").getValue("id")
        call.cancelAndJoin()
        check(wire.next("$/cancel").getValue("params").jsonObject["id"] == id)
        wire.receive(""""id":$id,"result":{}""")
        val pending = async { runCatching { client.call("pending") }.exceptionOrNull() }
        wire.next("pending")
        wire.close()
        check(pending.await() is IOException)
        check(runCatching { client.call("closed") }.exceptionOrNull() is IOException)
      }
    }
  }

  @Test
  fun eventsUseSubForCreditAndRequestIdForCancellationAndResubscribeOnGaps() = runBlocking {
    withTimeout(5000) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val updates = async { client.watch("connection.watch").take(4).toList() }
        for (sub in 11..13) {
          val call = wire.next("connection.watch")
          val id = call.getValue("id")
          check(call.getValue("params").jsonObject["credit"] == JsonPrimitive(0))
          wire.receive(""""id":$id,"result":{"sub":$sub,"snapshot":$sub}""")
          val credit = wire.next("$/credit")
          check("id" !in credit)
          check(credit.getValue("params") == Json.parseToJsonElement("""{"sub":$sub,"n":1}"""))
          val event =
            when (sub) {
              11 -> """"seq":1,"resync":true"""
              12 -> """"seq":2,"data":[0]"""
              else -> """"seq":1,"data":[1],"dropped":2"""
            }
          wire.receive(""""method":"$/event","params":{"sub":$sub,$event}""")
          check(wire.next("$/cancel").getValue("params").jsonObject["id"] == id)
        }
        val result = updates.await()
        check(result.take(3) == (11..13).map { StreamUpdate.Snapshot(JsonPrimitive(it)) })
        val batch = result.last() as StreamUpdate.Batch
        check(batch.dropped == 2L && batch.data.single() == JsonPrimitive(1))
      }
    }
  }
}
