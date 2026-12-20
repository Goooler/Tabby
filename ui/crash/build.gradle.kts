plugins {
  id("tabby.android.multiplatform")
  alias(libs.plugins.kotlin.serialization)
}

kotlin {
  jvm()
  sourceSets {
    commonMain.dependencies {
      implementation(projects.common)
      implementation(projects.ui)

      implementation(libs.composePreference)
    }
    androidMain.dependencies {
      implementation(projects.glue)
    }
  }
}
