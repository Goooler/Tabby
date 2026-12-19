package com.github.kr328.clash.core.concord

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

// Check the actual JNI frames against the schema shipped with the binaries.
internal class CheckedTransport(private val delegate: ConcordTransport, schema: String) :
  ConcordTransport by delegate {
  private val api = Json.parseToJsonElement(schema).jsonObject
  private val methods =
    api
      .getValue("methods")
      .jsonArray
      .map { it.jsonObject }
      .associateBy { it.getValue("name").jsonPrimitive.content }
  private val requests = ConcurrentHashMap<JsonElement, String>()
  private val streams = mutableMapOf<JsonElement, JsonObject>()
  private val verified = mutableSetOf<String>()

  private fun parse(bytes: ByteArray) = Json.parseToJsonElement(bytes.decodeToString()).jsonObject

  override fun send(message: ByteArray): Boolean {
    val request = parse(message)
    val name = request.getValue("method").jsonPrimitive.content
    if (!name.startsWith("$/")) {
      validate(methods.getValue(name).getValue("params").jsonObject, request.getValue("params"))
      requests[request.getValue("id")] = name
    }
    return delegate.send(message)
  }

  override val frames =
    delegate.frames.onEach { bytes ->
      val response = parse(bytes)
      val id = response["id"]
      if (id != null) {
        val name = checkNotNull(requests.remove(id))
        val method = methods.getValue(name)
        val result = response.getValue("result")
        if ("stream" in method) {
          val stream = result.jsonObject
          validate(method.getValue("snapshot").jsonObject, stream.getValue("snapshot"))
          streams[stream.getValue("sub")] =
            method.getValue("stream").jsonObject.getValue("event").jsonObject
        } else {
          validate(method.getValue("result").jsonObject, result)
        }
        verified += name
      } else {
        val event = response.getValue("params").jsonObject
        val type = streams.getValue(event.getValue("sub"))
        event.getValue("data").jsonArray.forEach { validate(type, it) }
      }
    }

  fun assertComplete() {
    assertThat(verified)
      .isEqualTo(
        setOf(
          "core.hello",
          "core.init",
          "tun.start",
          "traffic.watch",
          "tun.stop",
          "core.setPressure",
          "core.releaseMemory",
        ),
      )
  }

  private fun validate(schema: JsonObject, value: JsonElement) {
    schema["\$ref"]?.let {
      val name = it.jsonPrimitive.content.substringAfterLast('/')
      return validate(api.getValue("\$defs").jsonObject.getValue(name).jsonObject, value)
    }
    schema["oneOf"]?.let { choices ->
      val kind = value.jsonObject.getValue("kind")
      val choice =
        choices.jsonArray.single {
          it.jsonObject.getValue("properties").jsonObject.getValue("kind").jsonObject["const"] ==
            kind
        }
      return validate(choice.jsonObject, value)
    }
    schema["enum"]?.let { assertThat(it.jsonArray).contains(value) }
    val type = schema.getValue("type")
    val actual =
      when {
        value is JsonObject -> "object"
        value is JsonArray -> "array"
        value is JsonNull -> "null"
        value.jsonPrimitive.isString -> "string"
        value.jsonPrimitive.booleanOrNull != null -> "boolean"
        value.jsonPrimitive.longOrNull != null -> "integer"
        else -> "number"
      }
    assertThat(if (type is JsonArray) type else listOf(type), "allowed types for $value")
      .contains(JsonPrimitive(actual))
    if (value is JsonObject) {
      schema["required"]?.jsonArray?.forEach {
        assertThat(value.keys).contains(it.jsonPrimitive.content)
      }
      value.forEach { (key, child) ->
        assertThat(schema["properties"]?.jsonObject?.get(key), "schema for $key")
          .isNotNull()
          .given {
            validate(it.jsonObject, child)
          }
      }
    }
    if (value is JsonArray) value.forEach { validate(schema.getValue("items").jsonObject, it) }
  }
}
