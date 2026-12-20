plugins {
  id("tabby.android.multiplatform")
  alias(libs.plugins.kotlin.serialization)
}

kotlin {
  jvm()
  android { withHostTest {} }
  sourceSets {
    commonMain.dependencies {
      implementation(projects.common)
      implementation(projects.core.model)
      implementation(projects.ui)

      implementation(libs.composePreference)
      implementation(libs.reorderable)
    }
    androidMain.dependencies {
      implementation(projects.glue)
    }
  }
}
