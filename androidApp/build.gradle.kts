import com.android.build.api.variant.FilterConfiguration
import com.android.sdklib.devices.Abi
import de.undercouch.gradle.tasks.download.Download
import java.util.Properties

plugins {
  id("tabby.android.application")
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.download)
}

val supportedAbis = providers.gradleProperty("tabby.abis").get().split(",").toSet()

android {
  namespace = "com.github.kr328.clash.app"
  defaultConfig {
    applicationId = "io.github.goooler.tabby"
    targetSdk = 37
    versionName = "3.3.1"
    versionCode = checkNotNull(versionName).toVersionCode()
  }

  val releaseSigning =
    signingConfigs.create("release") {
      storeFile = file("release.keystore")
      storePassword = "demo.app"
      keyAlias = "key0"
      keyPassword = "demo.app"
    }

  buildTypes {
    all {
      buildConfigField("String", "COMMIT", "\"$commitHash\"")
      signingConfig = releaseSigning
    }
    release {
      optimization {
        enable = true
      }
    }
  }

  buildFeatures {
    buildConfig = true
  }

  packaging {
    jniLibs {
      useLegacyPackaging = true
      // Preserve the exact release binaries verified against dist.json.
      keepDebugSymbols += setOf("**/libconcord.so", "**/libconcord_tsnet.so")
      // The universal APK must only advertise ABIs that include Concord.
      val excludedAbis = Abi.entries.map { it.toString() } - supportedAbis
      excludes += excludedAbis.map { "**/$it/*.so" }
    }
    resources { excludes.add("DebugProbesKt.bin") }
  }

  splits {
    abi {
      isEnable = true
      isUniversalApk = true
      reset()
      // The default tabby.abis includes x86_64, which lint cannot infer.
      //noinspection ChromeOsAbiSupport
      include(*supportedAbis.toTypedArray())
    }
  }
}

androidComponents {
  onVariants { variant ->
    variant.outputs.forEach { output ->
      with(output) {
        val abiName =
          filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            ?: "universal"
        outputFileName =
          "Tabby-${versionName.get()}-${versionCode.get()}-$abiName-${variant.buildType}.apk"
      }
    }
  }
}

dependencies {
  implementation(projects.glue)
  implementation(projects.ui)
  implementation(projects.ui.crash)
  implementation(projects.ui.home)
  implementation(projects.ui.log)
  implementation(projects.ui.profile)
  implementation(projects.ui.proxy)
  implementation(projects.ui.settings)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.core)
  implementation(libs.jetbrains.androidx.navigation3.ui)
  implementation(libs.jetbrains.compose.uiToolingPreview)
  implementation(libs.koin.android)
  implementation(libs.kotlin.coroutine.android)

  debugImplementation(libs.jetbrains.compose.uiTooling)

  androidTestImplementation(libs.bundles.androidTest)
}

val downloadGeoFiles =
  tasks.register<Download>("downloadGeoFiles") {
    src(
      // https://github.com/MetaCubeX/meta-rules-dat
      listOf(
        "https://cdn.jsdelivr.net/gh/MetaCubeX/meta-rules-dat@release/geoip.metadb",
        "https://cdn.jsdelivr.net/gh/MetaCubeX/meta-rules-dat@release/geosite.dat",
        "https://cdn.jsdelivr.net/gh/MetaCubeX/meta-rules-dat@release/GeoLite2-ASN.mmdb",
      ),
    )
    dest("src/main/assets")
    onlyIfModified(true)
    eachFile {
      if (name == "GeoLite2-ASN.mmdb") {
        name = "ASN.mmdb"
      }
    }

    val rootProjectDir = rootProject.isolated.projectDirectory.asFile
    val skipDownloadGeoFiles = providers.provider {
      val propsFile =
        rootProjectDir.resolve("local.properties").takeIf { it.exists() }
          ?: rootProjectDir.resolve("gradle.properties")
      val properties = Properties().apply { propsFile.inputStream().use { load(it) } }
      properties.getProperty("skip.downloadGeoFiles").toBoolean() &&
        dest.exists() &&
        dest.listFiles().orEmpty().size == 3
    }
    // Skip the task when the flag is set.
    onlyIf { !skipDownloadGeoFiles.get() }
  }

tasks.preBuild { dependsOn(downloadGeoFiles) }

tasks.clean { delete(downloadGeoFiles) }

fun String.toVersionCode(): Int {
  val (major, minor, patch) = split('.').map { it.toInt() }
  return major * 1_000_000 + minor * 1_000 + patch
}

val commitHash
  get() =
    providers
      .exec { commandLine("git", "rev-parse", "--short=7", "HEAD") }
      .standardOutput
      .asText
      .get()
      .trim()
