plugins {
  id("tabby.android.multiplatform")
}

kotlin {
  sourceSets {
    commonMain.dependencies {
      implementation(projects.common)
      implementation(projects.core.model)
    }
  }
}
