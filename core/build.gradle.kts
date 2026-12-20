import com.android.build.gradle.tasks.ExternalNativeBuildJsonTask
import groovy.json.JsonSlurper
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipFile
import kotlin.io.path.createTempDirectory
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult

plugins {
  id("tabby.android.library")
  alias(libs.plugins.kotlin.parcelize)
  alias(libs.plugins.kotlin.serialization)
}

val concordPlatforms =
  providers.gradleProperty("tabby.abis").get().split(",").associateWith { abi ->
    when (abi) {
      "arm64-v8a" -> libs.concord.android.arm64 to "aarch64-linux-android"
      "x86_64" -> libs.concord.android.x64 to "x86_64-linux-android"
      else -> error("Unsupported Concord ABI: $abi")
    }
  }
val concord =
  configurations.create("concord") {
    isCanBeConsumed = false
    isTransitive = false
  }

fun DependencyHandlerScope.addConcordArtifacts(configuration: Configuration) {
  configuration(variantOf(libs.concord.header) { artifactType("h") })
  configuration(variantOf(libs.concord.api) { artifactType("json") })
  for ((archive, _) in concordPlatforms.values) {
    configuration(variantOf(archive) { artifactType("zip") })
  }
}

dependencies {
  implementation(projects.common)
  implementation(projects.core.model)
  implementation(libs.androidx.core)
  implementation(libs.bundles.ktor.client)
  implementation(libs.bytesize)
  implementation(libs.kotlin.coroutine.android)
  implementation(libs.kotlin.serialization.json)
  implementation(libs.ktor.client.encoding)

  testImplementation(libs.bundles.test)

  androidTestImplementation(libs.bundles.androidTest)

  addConcordArtifacts(concord)
}

val concordDir = layout.buildDirectory.dir("generated/concord")
val prepareConcord =
  tasks.register<PrepareConcord>("prepareConcord") {
    abiTargets = concordPlatforms.mapValues { it.value.second }
    artifacts = concord.incoming.artifacts.resolvedArtifacts.map { it.map(::ConcordArtifact) }
    checksums = layout.projectDirectory.file("concord/SHA256SUMS")
    destination = concordDir
  }

android {
  defaultConfig {
    @Suppress("ChromeOsAbiSupport") // tabby.abis includes x86_64 by default.
    ndk.abiFilters += concordPlatforms.keys
    externalNativeBuild.cmake.arguments += "-DANDROID_STL=none"
  }
  externalNativeBuild.cmake {
    path = file("src/main/cpp/CMakeLists.txt")
    version = "4.1.2"
  }
}

androidComponents {
  onVariants { variant ->
    variant.externalNativeBuild?.arguments?.add(concordDir.map { "-DCONCORD_DIR=${it.asFile}" })
    variant.sources.jniLibs?.addGeneratedSourceDirectory(prepareConcord, PrepareConcord::jniLibs)
    variant.deviceTests.values.forEach { test ->
      test.sources.assets?.addGeneratedSourceDirectory(prepareConcord, PrepareConcord::schema)
    }
  }
}

// CMake needs the header and libraries before the JNI sources are compiled.
tasks.withType<ExternalNativeBuildJsonTask>().configureEach { dependsOn(prepareConcord) }

class ConcordArtifact(artifact: ResolvedArtifactResult) {
  @get:InputFile @get:PathSensitive(PathSensitivity.NONE) val file = artifact.file
  @get:Input
  val name =
    "${(artifact.id.componentIdentifier as ModuleComponentIdentifier).module}.${file.extension}"
}

@CacheableTask
abstract class PrepareConcord : DefaultTask() {
  @get:Input abstract val abiTargets: MapProperty<String, String>
  @get:Nested abstract val artifacts: ListProperty<ConcordArtifact>

  @get:InputFile
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val checksums: RegularFileProperty

  @get:OutputDirectory abstract val destination: DirectoryProperty

  // Expose subdirectories of the same output to the Android variant API.
  @get:Internal val jniLibs = project.objects.directoryProperty().value(destination.dir("jniLibs"))
  @get:Internal val schema = project.objects.directoryProperty().value(destination.dir("schema"))

  @get:Inject abstract val fileSystem: FileSystemOperations

  @TaskAction
  fun prepare() {
    val targets = abiTargets.get()
    val archives = targets.keys.associateWith { "concord-android-$it.zip" }
    val interfaces = mapOf("concord.h" to "include", "api.json" to "schema")
    val files = verifiedInputs(interfaces.keys + archives.values)
    val hashes =
      checksums.get().asFile.readLines().associate {
        it.substringAfter("  ") to it.substringBefore("  ")
      }

    // Publish only after every interface and native library has passed verification.
    val staged = createTempDirectory(temporaryDir.toPath(), "verified").toFile()
    try {
      for ((name, dir) in interfaces) {
        files
          .getValue(name)
          .inputStream()
          .copyVerified(staged.resolve("$dir/$name"), hashes.getValue(name))
      }
      for ((abi, archive) in archives) {
        extractLibraries(
          files.getValue(archive),
          targets.getValue(abi),
          staged.resolve("jniLibs/$abi"),
        )
      }
      fileSystem.sync {
        from(staged)
        into(destination)
      }
    } finally {
      staged.deleteRecursively()
    }
  }

  private fun verifiedInputs(expected: Set<String>): Map<String, File> {
    val resolved = artifacts.get()
    val files = resolved.associate { it.name to it.file }
    check(files.size == resolved.size) { "Duplicate Concord artifacts" }
    check(files.keys == expected) {
      "Missing Concord artifacts: ${expected - files.keys}, unexpected: ${files.keys - expected}"
    }
    return files
  }

  private fun extractLibraries(archive: File, target: String, dir: File) {
    ZipFile(archive).use { zip ->
      fun open(name: String) =
        zip.getInputStream(checkNotNull(zip.getEntry(name)) { "Missing $name in ${archive.name}" })

      val manifest = open("dist.json").use { JsonSlurper().parse(it) as Map<*, *> }
      check(manifest["schema"] == 1 && manifest["target"] == target) {
        "Unexpected Concord manifest for $target"
      }
      for ((key, name) in mapOf("core" to "libconcord.so", "tsnet" to "libconcord_tsnet.so")) {
        val library = manifest[key] as? Map<*, *>
        val hash = library?.get("sha256")
        check(hash is String && library["file"] == name) { "Invalid $key entry for $target" }
        open(name).copyVerified(dir.resolve(name), hash)
      }
    }
  }

  private fun InputStream.copyVerified(file: File, expected: String) {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(this, digest).use { input ->
      file.parentFile.mkdirs()
      file.outputStream().use { input.copyTo(it) }
    }
    check(HexFormat.of().formatHex(digest.digest()) == expected) { "Invalid SHA-256 for $file" }
  }
}
