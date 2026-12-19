plugins {
  id("tabby.android.kmp")
  alias(libs.plugins.kotlin.serialization)
}

kotlin {
  jvm("desktop")
  iosArm64()
  iosSimulatorArm64()

  sourceSets {
    commonMain.dependencies {
      api(libs.kotlin.serialization.json)
    }
  }
}
