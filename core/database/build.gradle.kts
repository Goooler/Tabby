plugins {
  id("tabby.android.kmp")
  alias(libs.plugins.ksp)
  alias(libs.plugins.room)
}

kotlin {
  compilerOptions.freeCompilerArgs.add("-Xexpect-actual-classes")

  jvm()

  sourceSets {
    commonMain.dependencies {
      api(projects.core.model)
      api(libs.androidx.room.runtime)
      implementation(libs.androidx.sqlite.bundled)
    }
    commonTest.dependencies { implementation(kotlin("test")) }
  }
}

dependencies {
  add("kspAndroid", libs.androidx.room.compiler)
  add("kspJvm", libs.androidx.room.compiler)
}

room3 {
  schemaDirectory("$projectDir/schemas")
}
