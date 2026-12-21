package com.github.kr328.clash.core.concord

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFailure
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import com.github.kr328.clash.core.model.ProxySort
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Test

class ProxiesTest {
  private class Transport : ConcordTransport {
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private val sent = Channel<JsonObject>(Channel.UNLIMITED)
    override val frames = incoming.receiveAsFlow()

    override fun send(message: ByteArray) =
      sent.trySend(Json.parseToJsonElement(message.decodeToString()).jsonObject).isSuccess

    suspend fun next(method: String): JsonObject {
      val frame = sent.receive()
      assertThat(frame.text("method")).isEqualTo(method)
      return frame
    }

    suspend fun nextOrNull(): JsonObject? = withTimeoutOrNull(100.milliseconds) { sent.receive() }

    fun reply(frame: JsonObject, result: String) {
      receive(""""id":${frame.getValue("id")},"result":$result""")
    }

    fun receive(body: String) {
      incoming.trySend("""{"jsonrpc":"2.0",$body}""".encodeToByteArray()).getOrThrow()
    }

    override fun close() {
      incoming.close()
      sent.close()
    }
  }

  private val groupsJson =
    """
    {
      "order": ["Pick"],
      "groups": [{"name": "Pick", "type": "Selector", "now": "DIRECT", "all": ["DIRECT"]}],
      "nodes": [{"name": "DIRECT", "type": "Direct"}]
    }
    """
      .trimIndent()

  private suspend fun refresh(proxies: Proxies, wire: Transport) = coroutineScope {
    val deferred = async { proxies.refresh() }
    wire.reply(wire.next("proxy.groups"), groupsJson)
    deferred.await()
  }

  @Test
  fun probeStartedDuringInterfaceChangeWaitsForNewDelayMap() = runBlocking {
    withTimeout(5.seconds) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val runtime = ConcordRuntime(client, null)
        refresh(runtime.proxies, wire)

        val update = async { runtime.updateNetwork(emptyList(), interfaceChanged = true) }
        val networkFrame = wire.next("network.update")

        val probe = async { runtime.proxies.test("Pick", "DIRECT") }
        // Probe must wait for the network update so it does not write into the discarded map.
        assertThat(wire.nextOrNull()).isNull()

        wire.reply(networkFrame, "{}")
        update.await()

        wire.reply(wire.next("delay.test"), """{"name":"DIRECT","value":16}""")
        wire.reply(wire.next("proxy.groups"), groupsJson)
        probe.await()

        assertThat(runtime.proxies.group("Pick", ProxySort.Default).proxies.first().delay)
          .isEqualTo(16)
      }
    }
  }

  @Test
  fun dnsUpdateKeepsDelayVisibleWhenBatchFailsBeforeRpcReply() = runBlocking {
    withTimeout(5.seconds) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val runtime = ConcordRuntime(client, null)
        refresh(runtime.proxies, wire)

        val initial = async { runtime.proxies.test("Pick", "DIRECT") }
        wire.reply(wire.next("delay.test"), """{"name":"DIRECT","value":18}""")
        wire.reply(wire.next("proxy.groups"), groupsJson)
        initial.await()

        val batch = async { runtime.proxies.test("Pick") }
        wire.reply(wire.next("delay.run"), """{"sub":1,"snapshot":{}}""")
        wire.next("$/credit")
        val update = async { runtime.updateNetwork(listOf("1.1.1.1"), interfaceChanged = false) }
        val networkFrame = wire.next("network.update")

        // The core invalidated the probe, but the network update hasn't resumed in Kotlin yet.
        val failure = """{"type":"result","name":"DIRECT","url":"http://localhost/","value":-2}"""
        wire.receive(
          """"method":"$/event","params":{"sub":1,"seq":1,"data":[$failure,{"type":"done"}]}""",
        )
        // Cancellation confirms the entire batch was consumed before we release the RPC reply.
        wire.next("$/cancel")
        assertThat(runtime.proxies.group("Pick", ProxySort.Default).proxies.first().delay)
          .isEqualTo(18)

        wire.reply(networkFrame, "{}")
        update.await()
        wire.reply(wire.next("proxy.groups"), groupsJson)
        batch.await()

        assertThat(runtime.proxies.group("Pick", ProxySort.Default).proxies.first().delay)
          .isEqualTo(18)
      }
    }
  }

  @Test
  fun rejectedInterfaceChangeKeepsInFlightProbeResults() = runBlocking {
    withTimeout(5.seconds) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val runtime = ConcordRuntime(client, null)
        refresh(runtime.proxies, wire)
        val probe = async { runtime.proxies.test("Pick", "DIRECT") }
        val probeFrame = wire.next("delay.test")

        val update = async {
          runCatching { runtime.updateNetwork(emptyList(), interfaceChanged = true) }
        }
        val id = wire.next("network.update").getValue("id")
        wire.receive(""""id":$id,"error":{"code":-32602,"message":"rejected"}""")
        assertThat(update.await()).isFailure().isInstanceOf<RpcException>()

        wire.reply(probeFrame, """{"name":"DIRECT","value":23}""")
        wire.reply(wire.next("proxy.groups"), groupsJson)
        probe.await()
        assertThat(runtime.proxies.group("Pick", ProxySort.Default).proxies.first().delay)
          .isEqualTo(23)
      }
    }
  }

  @Test
  fun dnsOnlyUpdatePreservesDelaysAndIgnoresStaleFailure() = runBlocking {
    withTimeout(5.seconds) {
      val wire = Transport()
      ConcordClient(wire).use { client ->
        val runtime = ConcordRuntime(client, null)
        refresh(runtime.proxies, wire)

        val oldProbe = async { runtime.proxies.test("Pick", "DIRECT") }
        val oldFrame = wire.next("delay.test")

        val firstUpdate = async {
          runtime.updateNetwork(listOf("1.1.1.1"), interfaceChanged = false)
        }
        wire.reply(wire.next("network.update"), "{}")
        firstUpdate.await()

        val freshProbe = async { runtime.proxies.test("Pick", "DIRECT") }
        wire.reply(wire.next("delay.test"), """{"name":"DIRECT","value":16}""")
        wire.reply(wire.next("proxy.groups"), groupsJson)
        freshProbe.await()

        assertThat(runtime.proxies.group("Pick", ProxySort.Default).proxies.first().delay)
          .isEqualTo(16)

        // A DNS-only update preserves existing delays while isolating old in-flight writes.
        val secondUpdate = async {
          runtime.updateNetwork(listOf("8.8.8.8"), interfaceChanged = false)
        }
        wire.reply(wire.next("network.update"), "{}")
        secondUpdate.await()

        assertThat(runtime.proxies.group("Pick", ProxySort.Default).proxies.first().delay)
          .isEqualTo(16)

        // Concord reports invalidated in-flight probes as negative values; the stale write must
        // not overwrite the newer 16 ms result.
        wire.reply(oldFrame, """{"name":"DIRECT","value":-2}""")
        wire.reply(wire.next("proxy.groups"), groupsJson)
        oldProbe.await()

        assertThat(runtime.proxies.group("Pick", ProxySort.Default).proxies.first().delay)
          .isEqualTo(16)
      }
    }
  }
}
