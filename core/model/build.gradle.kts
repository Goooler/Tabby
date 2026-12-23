import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
  id("tabby.android.kmp")
  alias(libs.plugins.kotlin.parcelize)
  alias(libs.plugins.kotlin.serialization)
}

parcelize {
  @OptIn(ExperimentalKotlinGradlePluginApi::class)
  implicitlyAddParcelableSupertype = true
}

kotlin {
  jvm()

  sourceSets {
    commonMain.dependencies {
      api(libs.kotlin.serialization.json)
    }
  }
}
