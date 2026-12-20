plugins {
  id("tabby.android.multiplatform")
}

kotlin {
  jvm()
  sourceSets {
    commonMain.dependencies {
      implementation(projects.common)
      implementation(projects.core.model)
    }
  }
}
