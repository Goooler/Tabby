plugins {
  id("tabby.android.kmp")
  alias(libs.plugins.kotlin.parcelize)
  alias(libs.plugins.kotlin.serialization)
}

kotlin {
  compilerOptions.freeCompilerArgs.add("-Xexpect-actual-classes")

  android {
    compilerOptions.freeCompilerArgs.addAll(
      "-P",
      "plugin:org.jetbrains.kotlin.parcelize:additionalAnnotation=com.github.kr328.clash.core.model.Parcelize",
    )
  }
  jvm("desktop")
  iosArm64()
  iosSimulatorArm64()

  sourceSets {
    commonMain.dependencies {
      api(libs.kotlin.serialization.json)
    }
  }
}
