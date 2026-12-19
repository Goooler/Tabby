plugins {
  id("tabby.android.multiplatform")
  alias(libs.plugins.kotlin.serialization)
}

kotlin {
  sourceSets {
    commonMain.dependencies {
      implementation(projects.ui)
    }
    androidMain.dependencies {
      implementation(projects.glue)
    }
  }
}
