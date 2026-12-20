import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  id("tabby.base")
  id("org.jetbrains.kotlin.multiplatform")
  id("com.android.kotlin.multiplatform.library")
}

kotlin {
  android {
    namespace = androidNamespace
    compileSdk { configureCompileSdk() }
    lint.disableVersionChecks()
    minSdk = MIN_SDK
    compilerOptions.jvmTarget = JvmTarget.fromTarget(libs.versions.jvmTarget.get())
  }
}
