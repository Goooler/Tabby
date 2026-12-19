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

  for (abi in listOf("arm64-v8a", "x86_64")) {
    add(concord.name, "io.github.goooler.concord:concord-android-$abi:$concordVersion@zip")
  }
}

androidComponents.onVariants { variant ->
  val prepareConcord =
    tasks.register<PrepareConcord>(
      "prepare${variant.name.replaceFirstChar { it.uppercase() }}Concord",
    ) {
      releaseTag.set(concordVersion)
      archives.from(concord)
      checksums.set(layout.projectDirectory.file("concord/SHA256SUMS"))
    }
  variant.sources.jniLibs!!.addGeneratedSourceDirectory(prepareConcord, PrepareConcord::jniLibs)
}

android {
  buildFeatures.buildConfig = true
  defaultConfig.buildConfigField("String", "CONCORD_VERSION", "\"$concordVersion\"")
}

@CacheableTask
abstract class PrepareConcord : DefaultTask() {
  @get:Input abstract val releaseTag: Property<String>

  @get:InputFiles
  @get:PathSensitive(PathSensitivity.NAME_ONLY)
  abstract val archives: ConfigurableFileCollection

  @get:InputFile
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val checksums: RegularFileProperty

  @get:OutputDirectory abstract val jniLibs: DirectoryProperty

  @TaskAction
  fun prepare() {
    val hashes =
      checksums.get().asFile.readLines().associate {
        it.substringAfter("  ") to it.substringBefore("  ")
      }
    val output = jniLibs.get().asFile
    output.deleteRecursively()
    for (archive in archives) {
      // Gradle can append the Ivy revision to the downloaded asset name.
      val asset = archive.nameWithoutExtension.removeSuffix("-${releaseTag.get()}")
      check(archive.inputStream().use { sha256(it) } == hashes.getValue("$asset.zip")) {
        "Invalid SHA-256 for ${archive.name}"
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
        val dir = output.resolve(abi).apply { mkdirs() }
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
