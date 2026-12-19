plugins {
  id("tabby.android.multiplatform")
}

kotlin {
  sourceSets {
    commonMain.dependencies {
      implementation(projects.core.model)
      implementation(projects.common)
    }
  }
}
