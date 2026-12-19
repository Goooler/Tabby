import groovy.json.JsonSlurper
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipFile

plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.parcelize)
  alias(libs.plugins.kotlin.serialization)
}

val concordVersion = libs.versions.concord.get()
val concord =
  configurations.create("concord") {
    isCanBeConsumed = false
    isTransitive = false
  }

dependencies {
  implementation(projects.core.model)
  implementation(projects.common)
  implementation(libs.androidx.core)
  implementation(libs.kotlin.coroutine.android)
  implementation(libs.kotlin.serialization.json)
  implementation(libs.bytesize)
  implementation(libs.ktor.client.core)
  implementation(libs.ktor.client.cio)
  implementation(libs.ktor.client.encoding)

  testImplementation(libs.junit)
  testImplementation(libs.kotlin.coroutine.test)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.junit)

  add(concord.name, "io.github.goooler.concord:concord:$concordVersion@h")
  add(concord.name, "io.github.goooler.concord:api:$concordVersion@json")
  for (abi in listOf("arm64-v8a", "x86_64")) {
    add(concord.name, "io.github.goooler.concord:concord-android-$abi:$concordVersion@zip")
  }
}

val concordDir = layout.buildDirectory.dir("generated/concord").get().asFile
val prepareConcord =
  tasks.register<PrepareConcord>("prepareConcord") {
    releaseTag.set(concordVersion)
    artifacts.from(concord)
    // Renovate updates both ZIPs. Changes to the C header or RPC schema need review.
    checksums.put(
      "android-v0.1.0+3/concord-android-arm64-v8a.zip",
      "865a212dd0cd63eb737b9e42f5f18958e8adc1adc6adeaf026be5462fb07853a",
    )
    checksums.put(
      "android-v0.1.0+3/concord-android-x86_64.zip",
      "d820b86ab23fb34af94716f53f33b57f4d07afad768191eb96b73bbea6ac3d01",
    )
    checksums.put("concord.h", "58205d1b3e0ac26a40f4ec06d85b3fbc3bd52fc6dad2943fc0ea142db7b4e14e")
    checksums.put("api.json", "ea395b318945c5ba72d298df0f72a299ba89d4feea7794c4f4608cba926c9b86")
    destination.set(concordDir)
  }

android {
  buildFeatures.buildConfig = true
  defaultConfig {
    buildConfigField("String", "CONCORD_VERSION", "\"$concordVersion\"")
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    ndk.abiFilters += listOf("arm64-v8a", "x86_64")
    externalNativeBuild.cmake.arguments += listOf("-DCONCORD_DIR=$concordDir", "-DANDROID_STL=none")
  }
  externalNativeBuild.cmake {
    path = file("src/main/cpp/CMakeLists.txt")
    version = "4.1.2"
  }
  sourceSets.named("main") { jniLibs.srcDir(concordDir.resolve("jniLibs")) }
  sourceSets.named("androidTest") { assets.srcDir(concordDir.resolve("schema")) }
}

tasks.named("preBuild") { dependsOn(prepareConcord) }

@CacheableTask
abstract class PrepareConcord : DefaultTask() {
  @get:Input abstract val releaseTag: Property<String>

  @get:InputFiles
  @get:PathSensitive(PathSensitivity.NAME_ONLY)
  abstract val artifacts: ConfigurableFileCollection

  @get:Input abstract val checksums: MapProperty<String, String>

  @get:OutputDirectory abstract val destination: DirectoryProperty

  @TaskAction
  fun prepare() {
    val output = destination.get().asFile
    output.deleteRecursively()
    for (archive in artifacts) {
      // Gradle can append the Ivy revision to the downloaded asset name.
      val asset = archive.nameWithoutExtension.removeSuffix("-${releaseTag.get()}")
      val checksumKey =
        if (archive.extension == "zip") "${releaseTag.get()}/$asset.zip"
        else "$asset.${archive.extension}"
      check(archive.inputStream().use { sha256(it) } == checksums.get()[checksumKey]) {
        "Missing or invalid SHA-256 for $checksumKey"
      }
      when (archive.extension) {
        "h" -> {
          archive.copyTo(output.resolve("include/concord.h"))
          continue
        }
        "json" -> {
          archive.copyTo(output.resolve("schema/api.json"))
          continue
        }
      }
      val abi = asset.removePrefix("concord-android-")
      val target =
        when (abi) {
          "arm64-v8a" -> "aarch64-linux-android"
          "x86_64" -> "x86_64-linux-android"
          else -> error("Unsupported Concord ABI: $abi")
        }
      ZipFile(archive).use { zip ->
        val manifest =
          zip.getInputStream(zip.getEntry("dist.json")).use {
            JsonSlurper().parse(it) as Map<*, *>
          }
        check(manifest["schema"] == 1 && manifest["target"] == target) {
          "Unexpected Concord manifest for $abi"
        }
        val dir = output.resolve("jniLibs/$abi").apply { mkdirs() }
        for ((key, name) in mapOf("core" to "libconcord.so", "tsnet" to "libconcord_tsnet.so")) {
          val library = manifest[key] as Map<*, *>
          check(library["file"] == name) { "Unexpected Concord $key library for $abi" }
          zip.getInputStream(zip.getEntry(name)).use { input ->
            dir.resolve(name).outputStream().use { out ->
              check(sha256(input, out) == library["sha256"]) { "Invalid SHA-256 for $abi/$name" }
            }
          }
        }
      }
    }
  }

  private fun sha256(
    input: InputStream,
    output: OutputStream = OutputStream.nullOutputStream(),
  ): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(input, digest).copyTo(output)
    return HexFormat.of().formatHex(digest.digest())
  }
}
