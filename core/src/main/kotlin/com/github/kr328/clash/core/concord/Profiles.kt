package com.github.kr328.clash.core.concord

import android.content.Context
import android.os.Build
import co.touchlab.kermit.Logger
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.Provider
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.contentOrNull

internal fun JsonObject.number(key: String) =
  get(key)?.takeUnless { it == JsonNull }?.jsonPrimitive?.long ?: 0L

internal fun JsonObject.flag(key: String) = get(key)?.jsonPrimitive?.booleanOrNull == true

internal fun JsonObject.array(key: String) = (get(key) as? JsonArray).orEmpty()

internal fun JsonObject.obj(key: String) = get(key) as? JsonObject ?: JsonObject(emptyMap())

internal fun strings(values: List<String>) = JsonArray(values.map(::JsonPrimitive))

internal val Context.appVersion: String
  get() = packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown"

internal suspend fun ConcordClient.init(context: Context): JsonObject {
  // Imported profiles and the staging directory both contain provider caches confined by Concord.
  val home = context.filesDir
  return withTimeout(15.seconds) { initialize(home, Build.VERSION.SDK_INT, context.appVersion) }
}

internal data class ProviderFile(
  val name: String,
  val file: File,
  val url: String?,
  val headers: Map<String, List<String>>,
)

private fun JsonObject.merge(patch: JsonObject): JsonObject =
  JsonObject(
    toMutableMap().apply {
      for ((key, value) in patch) {
        this[key] = if (value is JsonObject) obj(key).merge(value) else value
      }
    },
  )

private val defaultServers = listOf("223.5.5.5", "119.29.29.29", "8.8.4.4", "1.0.0.1")
private val fakeIpFilter =
  listOf(
    "+.stun.*.*",
    "+.stun.*.*.*",
    "+.stun.*.*.*.*",
    "+.stun.*.*.*.*.*",
    "lens.l.google.com",
    "*.n.n.srv.nintendo.net",
    "+.stun.playstation.net",
    "xbox.*.*.microsoft.com",
    "*.*.xboxlive.com",
    "*.msftncsi.com",
    "*.msftconnecttest.com",
    "*.mcdn.bilivideo.cn",
    "WORKGROUP",
  )

private fun dns(config: JsonObject): JsonObject {
  val original = config.obj("dns")
  val append =
    config.obj("clash-for-android")["append-system-dns"]?.jsonPrimitive?.booleanOrNull
      ?: !original.flag("enable")
  return buildJsonObject {
    if (!original.flag("enable")) {
      put("enhanced-mode", "fake-ip")
      put("fake-ip-range", "28.0.0.0/8")
      put("fake-ip-filter", strings(fakeIpFilter))
    }
    original.forEach { (key, value) -> put(key, value) }
    put("enable", true)
    val servers = original.array("nameserver").ifEmpty { strings(defaultServers) }
    put(
      "nameserver",
      JsonArray(if (append) (servers + JsonPrimitive("system://")).distinct() else servers),
    )
  }
}

private fun providerFiles(
  dir: File,
  kind: String,
  providers: JsonObject,
  files: MutableList<ProviderFile>,
) = buildJsonObject {
  for ((name, entry) in providers) {
    val provider = entry.jsonObject
    val url = provider.text("url")?.takeIf(String::isNotBlank)
    val path =
      provider.text("path")?.takeIf(String::isNotBlank)
        ?: url?.let {
          val bytes = it.encodeToByteArray()
          fun cachePath(algorithm: String) =
            "$kind/${MessageDigest.getInstance(algorithm).digest(bytes).toHexString()}"
          // Older Tabby releases used mihomo's URL hash as the cache filename.
          // Reuse an existing file in place so upgrades also work offline.
          val current = cachePath("SHA-256")
          val root = dir.resolve("providers")
          if (root.resolve(current).isFile) current
          else cachePath("MD5").takeIf { path -> root.resolve(path).isFile } ?: current
        }
    if (path == null || provider.text("type") == "inline") {
      put(name, provider)
      continue
    }
    val root = dir.resolve("providers").canonicalFile
    val file = root.resolve(path.trimStart('/')).canonicalFile
    require(file != root && file.startsWith(root)) { "Invalid provider path for $name" }
    val headers =
      provider.obj("header").mapValues { (_, value) ->
        if (value is JsonArray) value.map { it.jsonPrimitive.content }
        else listOf(value.jsonPrimitive.content)
      }
    files += ProviderFile(name, file, url, headers)
    put(name, JsonObject(provider + ("path" to JsonPrimitive(file.absolutePath))))
  }
}

internal data class Overlay(
  val config: JsonObject,
  val host: JsonObject,
  val providers: List<ProviderFile>,
  val ignored: List<String>,
)

internal const val SYSTEM_PROXY_NAME = "tabby-system-http"

// These settings belong to the Android host or are unsupported. A recipe retains
// source keys by default, so omitting them from the overlay alone is insufficient.
private val removedSettings =
  setOf(
    "external-controller",
    "external-controller-tls",
    "external-controller-cors",
    "external-ui",
    "external-ui-name",
    "external-ui-url",
    "secret",
    "clash-for-android",
    "geodata-mode",
  )

// Concord reads the large sections from the source and Tabby rewrites provider paths below.
private val excludedSettings =
  removedSettings +
    setOf(
      "rule",
      "rules",
      "sub-rules",
      "proxies",
      "proxy-groups",
      "proxy-providers",
      "rule-providers",
    )

internal fun androidOverlay(
  dir: File,
  base: JsonObject,
  persistent: ConfigurationOverride,
  session: ConfigurationOverride,
  systemProxy: InetSocketAddress? = null,
): Overlay {
  val overrides =
    Json.encodeToJsonElement(ConfigurationOverride.serializer(), persistent)
      .jsonObject
      .merge(Json.encodeToJsonElement(ConfigurationOverride.serializer(), session).jsonObject)
  val config = base.merge(overrides)
  val files = mutableListOf<ProviderFile>()
  // These keys never reach the core, so core.lastWarnings cannot report them.
  val listeners = mutableListOf<JsonObject>()
  val ignored = buildList {
    config.array("listeners").forEachIndexed { index, entry ->
      val listener = entry.jsonObject
      when (listener.text("type")?.lowercase()) {
        "redir",
        "tun",
        "tproxy" -> add("listeners[$index].type")
        else -> listeners += listener
      }
    }
    for (key in
      listOf("external-controller-tls", "external-ui", "external-ui-url", "external-ui-name")) {
      if (!base.text(key).isNullOrBlank()) add(key)
    }
    if (base.flag("geodata-mode")) add("geodata-mode")
    if (!base.obj("tun").text("stack").isNullOrBlank()) add("tun.stack")
    for (key in listOf("redir-port", "tproxy-port")) if (base.number(key) != 0L) add(key)
  }
  val overlay = buildJsonObject {
    config.forEach { (key, value) ->
      if (key !in excludedSettings && value != JsonNull) put(key, value)
    }
    put("interface-name", "")
    put("routing-mark", 0)
    put("redir-port", 0)
    put("tproxy-port", 0)
    put(
      "profile",
      config
        .obj("profile")
        .merge(
          buildJsonObject {
            put("store-selected", false)
            put("store-fake-ip", true)
          },
        ),
    )
    put("dns", dns(config))
    put(
      "tun",
      JsonObject(config.obj("tun") - "stack")
        .merge(
          buildJsonObject {
            put("enable", false)
            put("auto-route", false)
            put("auto-detect-interface", false)
          },
        ),
    )
    if (systemProxy != null) {
      require(systemProxy.address?.isLoopbackAddress == true && systemProxy.port > 0)
      require(listeners.none { it.jsonObject.text("name") == SYSTEM_PROXY_NAME }) {
        "Reserved listener name: $SYSTEM_PROXY_NAME"
      }
      listeners += buildJsonObject {
        put("name", SYSTEM_PROXY_NAME)
        put("type", "http")
        put("listen", systemProxy.address.hostAddress)
        put("port", systemProxy.port)
        // Android cannot supply proxy credentials. Only this loopback listener is open.
        put("users", JsonArray(emptyList()))
      }
    }
    put("listeners", JsonArray(listeners))
    for ((key, kind) in mapOf("proxy-providers" to "proxies", "rule-providers" to "rules")) {
      if (config.obj(key).isNotEmpty()) put(key, providerFiles(dir, kind, config.obj(key), files))
    }
  }
  val host = buildJsonObject {
    put("externalController", overrides.text("external-controller").orEmpty())
    put("secret", overrides.text("secret").orEmpty())
    val cors = overrides.obj("external-controller-cors")
    putJsonObject("externalControllerCors") {
      cors["allow-origins"]?.let { put("allowOrigins", it) }
      cors["allow-private-network"]?.let { put("allowPrivateNetwork", it) }
    }
  }
  return Overlay(overlay, host, files, ignored)
}

private fun profileRef(file: File) = buildJsonObject { put("path", file.absolutePath) }

internal fun wholeProfile(
  file: File,
  host: JsonObject,
  selections: Map<String, String> = emptyMap(),
) = buildJsonObject {
  putJsonObject("source") {
    putJsonObject("whole") {
      put("path", file.absolutePath)
      put("host", host)
      put("selection", JsonObject(selections.mapValues { JsonPrimitive(it.value) }))
    }
  }
}

internal fun Overlay.recipe(source: File, base: JsonObject) = buildJsonObject {
  putJsonObject("compose") {
    put("source", profileRef(source))
    put(
      "patch",
      buildJsonArray {
        for (key in removedSettings) {
          addJsonObject {
            put("op", "delete")
            put("path", "/$key")
          }
        }
        // Replace entire sections so filtered fields such as tun.stack stay removed.
        for ((key, value) in config) {
          if (value == base[key]) continue
          addJsonObject {
            put("op", "replace")
            put("path", "/" + key.replace("~", "~0").replace("/", "~1"))
            put("value", value)
          }
        }
      },
    )
  }
}

private const val SNAPSHOT_DIR = "profile-snapshots"

// Only the background process prepares profiles. Run once at its startup, before any clients
// can be validating a subscription or loading the active profile concurrently.
fun clearStaleProfileSnapshots(home: File) {
  val snapshot = Regex("""profile-[0-9]+\.(yaml|json)""")
  // Older builds wrote the same temporary files directly under the Concord home.
  for (directory in listOf(home, home.resolve(SNAPSHOT_DIR))) {
    directory.listFiles()?.forEach { file ->
      if (snapshot.matches(file.name) && file.isFile && !file.delete()) {
        Logger.w("Could not remove a stale Concord profile snapshot")
      }
    }
  }
}

internal suspend fun ConcordClient.prepareProfile(
  dir: File,
  persistent: ConfigurationOverride,
  session: ConfigurationOverride,
  selections: Map<String, String>,
  subscription: Subscription? = null,
  systemProxy: InetSocketAddress? = null,
  apply: suspend (JsonObject, Overlay) -> Unit = { _, _ -> },
) {
  // Validate and apply a single immutable input even if the subscription changes concurrently.
  val snapshots = home.resolve(SNAPSHOT_DIR).apply { mkdirs() }
  val source = File.createTempFile("profile-", ".yaml", snapshots)
  val recipe = source.resolveSibling("${source.nameWithoutExtension}.json")
  try {
    dir.resolve("config.yaml").copyTo(source, overwrite = true)
    val ref = profileRef(source)
    val inspect = call("profile.inspect", buildJsonObject { put("profile", ref) }).jsonObject
    val base = inspect.getValue("config").jsonObject
    require(inspect.number("proxies") > 0 || base.obj("proxy-providers").isNotEmpty()) {
      "Profile does not contain proxies or proxy-providers"
    }
    val overlay = androidOverlay(dir, base, persistent, session, systemProxy)
    subscription?.providers(overlay.providers)
    // Both RPCs read the same recipe. Large rule sets stay in the native core.
    recipe.writeText(overlay.recipe(source, base).toString())
    val issues =
      call("config.validate", buildJsonObject { put("profile", profileRef(recipe)) })
        .jsonObject
        .getValue("issues")
        .jsonArray
    require(issues.isEmpty()) {
      issues.joinToString("\n") { it.jsonObject.text("message").orEmpty() }
    }
    apply(wholeProfile(recipe, overlay.host, selections), overlay)
  } finally {
    source.delete()
    recipe.delete()
  }
}

internal suspend fun ConcordClient.applyProfile(params: JsonObject, overlay: Overlay): JsonObject {
  suspend fun apply(): JsonObject {
    call("config.apply", params)
    val general = call("config.general").jsonObject
    check(!general.flag("fellBack")) { "Concord rejected the profile" }
    return general
  }

  if (
    overlay.config.obj("proxy-providers").isEmpty() &&
      overlay.config.obj("rule-providers").isEmpty()
  )
    return apply()

  // Even cached providers can load after config.apply returns. An empty group can
  // route through COMPATIBLE (direct). Subscribe before applying so we cannot miss
  // the first result. On resync recheck the live list without applying again.
  var general: JsonObject? = null
  watch("events.watch").first { update ->
    if (general == null) general = apply()
    val pending = providers().filter { it.updatedAt == 0L }
    if (pending.isEmpty()) return@first true
    if (update is StreamUpdate.Batch) {
      for (item in update.data) {
        val event = item.jsonObject
        if (
          event.text("type") != "resourceUpdate" ||
            event.text("phase") != "failed" ||
            event.text("error") == "superseded"
        )
          continue
        val kind =
          when (event.text("kind")) {
            "proxyProvider" -> Provider.Type.Proxy
            "ruleProvider" -> Provider.Type.Rule
            else -> continue
          }
        check(pending.none { it.name == event.text("name") && it.type == kind }) {
          "Concord could not load a provider"
        }
      }
    }
    false
  }
  return checkNotNull(general)
}
