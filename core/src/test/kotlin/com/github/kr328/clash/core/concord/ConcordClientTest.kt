package com.github.kr328.clash.core.concord

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContainKey
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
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
      assertThat(frame["jsonrpc"]).isEqualTo(JsonPrimitive("2.0"))
      assertThat(frame["method"]).isEqualTo(JsonPrimitive(method))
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
  fun helloKeepsServerVersionSeparateFromAppVersionAndBuild() = runBlocking {
    withTimeout(5.seconds) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val request = async { client.hello("3.3.1") }
        val id = wire.next("core.hello").getValue("id")
        wire.receive(
          """"id":$id,"result":{
            "protocol":1,"limits":{"maxMessage":1024},
            "server":{"implementation":"concord","version":"0.2.0","build":"abc123"}
          }""",
        )
        request.await()
        assertThat(client.clientVersion).isEqualTo("3.3.1")
        assertThat(client.serverVersion).isEqualTo("0.2.0")
      }
    }
  }

  @Test
  fun uncorrelatedErrorsLeavePendingRequestsAndSessionIntact() = runBlocking {
    withTimeout(5.seconds) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val request = async { client.call("config.general") }
        val id = wire.next("config.general").getValue("id")
        wire.receive(""""id":null,"error":{"code":-32000,"message":"payload_too_large"}""")
        wire.receive(""""id":$id,"result":true""")
        assertThat(request.await()).isEqualTo(JsonPrimitive(true))
        val next = async { client.call("engine.state") }
        val second = wire.next("engine.state").getValue("id")
        wire.receive(""""id":$second,"result":false""")
        assertThat(next.await()).isEqualTo(JsonPrimitive(false))
      }
    }
  }

  @Test
  fun missingReplyCancelsTheOriginalRequest() = runTest {
    val wire = Transport()
    ConcordClient(wire).use { client ->
      val lost = async { runCatching { client.call("config.general") }.exceptionOrNull() }
      val id = wire.next("config.general").getValue("id")
      assertThat(lost.await()).isNotNull().isInstanceOf<IOException>()
      assertThat(wire.next("$/cancel").getValue("params").jsonObject["id"]).isEqualTo(id)
    }
  }

  @Test
  fun nativeBurstPreservesFrameOrderUntilReceiverCloses() = runBlocking {
    val receiver = NativeReceiver()
    repeat(200) { assertThat(receiver.deliver(byteArrayOf(it.toByte()))).isTrue() }
    receiver.closed()
    assertThat(receiver.deliver(byteArrayOf())).isFalse()
    repeat(200) { assertThat(receiver.frames.receive().single()).isEqualTo(it.toByte()) }
    assertThat(receiver.frames.receiveCatching().isClosed).isTrue()
  }

  @Test
  fun tunFaultsSurviveBatchesAndStreamResync() = runBlocking {
    withTimeout(5.seconds) {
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
        assertThat(updates.await().map { it.hasTunFault() }).containsExactly(false, true, true)
        assertThat(wire.next("$/cancel").getValue("params").jsonObject["id"]).isEqualTo(retry)
      }
    }
  }

  @Test
  fun deferOnlyTheFinalWatchCancellationUntilShutdownCompletes() = runBlocking {
    withTimeout(5.seconds) {
      for (pending in listOf(true, false)) {
        val wire = Transport()
        ConcordClient(wire).use { client ->
          val lifetime = Job()
          val updates = async { client.watch("proxy.watch", cancelAfter = lifetime).collect {} }
          val first = wire.next("proxy.watch").getValue("id")
          wire.receive(""""id":$first,"result":{"sub":21,"snapshot":{}}""")
          wire.next("$/credit")
          wire.receive(""""method":"$/event","params":{"sub":21,"resync":true}""")
          assertThat(wire.next("$/cancel").getValue("params").jsonObject["id"]).isEqualTo(first)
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
          assertThat(wire.next("$/cancel").getValue("params").jsonObject["id"]).isEqualTo(last)
        }
      }
    }
  }

  @Test
  fun outOfOrderRepliesAndErrors() = runBlocking {
    withTimeout(5.seconds) {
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
        assertThat(second.await()).isEqualTo(JsonPrimitive("猫🐈"))
        val error = first.await()
        assertThat(error).isNotNull().isInstanceOf<RpcException>().given { rpc ->
          assertThat(rpc.code).isEqualTo(-32602)
          assertThat(rpc.message).isEqualTo("bad")
        }
      }
    }
  }

  @Test
  fun cancellationDiscardsLateReplyAndDisconnectFailsPendingCalls() =
    runBlocking<Unit> {
      withTimeout(5.seconds) {
        val wire = Transport()
        ConcordClient(wire).use { client ->
          val call = async { client.call("cancelled") }
          val id = wire.next("cancelled").getValue("id")
          call.cancelAndJoin()
          assertThat(wire.next("$/cancel").getValue("params").jsonObject["id"]).isEqualTo(id)
          wire.receive(""""id":$id,"result":{}""")
          val pending = async { runCatching { client.call("pending") }.exceptionOrNull() }
          wire.next("pending")
          wire.close()
          assertThat(pending.await()).isNotNull().isInstanceOf<IOException>()
          assertThat(runCatching { client.call("closed") }).isFailure().isInstanceOf<IOException>()
        }
      }
    }

  @Test
  fun eventsUseSubForCreditAndRequestIdForCancellationAndResubscribeOnGaps() = runBlocking {
    withTimeout(5.seconds) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val updates = async { client.watch("connection.watch").take(4).toList() }
        for (sub in 11..13) {
          val call = wire.next("connection.watch")
          val id = call.getValue("id")
          assertThat(call.getValue("params").jsonObject["credit"]).isEqualTo(JsonPrimitive(0))
          wire.receive(""""id":$id,"result":{"sub":$sub,"snapshot":$sub}""")
          val credit = wire.next("$/credit")
          assertThat(credit).doesNotContainKey("id")
          assertThat(credit.getValue("params"))
            .isEqualTo(Json.parseToJsonElement("""{"sub":$sub,"n":1}"""))
          val event =
            when (sub) {
              11 -> """"seq":1,"resync":true"""
              12 -> """"seq":2,"data":[0]"""
              else -> """"seq":1,"data":[1],"dropped":2"""
            }
          wire.receive(""""method":"$/event","params":{"sub":$sub,$event}""")
          assertThat(wire.next("$/cancel").getValue("params").jsonObject["id"]).isEqualTo(id)
        }
        val result = updates.await()
        assertThat(result.take(3))
          .isEqualTo((11..13).map { StreamUpdate.Snapshot(JsonPrimitive(it)) })
        val batch = result.last() as StreamUpdate.Batch
        assertThat(batch.dropped).isEqualTo(2L)
        assertThat(batch.data.single()).isEqualTo(JsonPrimitive(1))
      }
    }
  }
}
