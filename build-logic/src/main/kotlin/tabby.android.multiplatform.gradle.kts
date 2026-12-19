plugins {
  id("tabby.android.kmp")
  id("com.android.lint")
  id("tabby.compose")
}

kotlin {
  android {
    androidResources.enable = true
  }

  sourceSets {
    commonMain.dependencies {
      implementation(libs.jetbrains.androidx.lifecycle.runtimeCompose)
      implementation(libs.jetbrains.androidx.lifecycle.viewmodelCompose)
      implementation(libs.jetbrains.androidx.lifecycle.viewmodelNavigation3)
      implementation(libs.jetbrains.androidx.navigation3.ui)
      implementation(libs.jetbrains.compose.components.resources)
      implementation(libs.jetbrains.compose.foundation)
      implementation(libs.jetbrains.compose.material3)
      implementation(libs.jetbrains.compose.runtime)
      implementation(libs.jetbrains.compose.ui)
      implementation(libs.jetbrains.compose.uiToolingPreview)
      implementation(libs.koin.viewModel)
    }
    commonTest.dependencies {
      implementation(kotlin("test"))
      implementation(libs.assertk)
      implementation(libs.kotlin.coroutine.test)
    }
    configureEach {
      if (name == "androidHostTest" || name == "jvmTest") {
        dependencies { implementation(libs.junit) }
      }
    }
  }

  compilerOptions.optIn.addAll(
    "androidx.compose.foundation.ExperimentalFoundationApi",
    "androidx.compose.material3.ExperimentalMaterial3Api",
  )
}

dependencies {
  // Keep previews available in the IDE without exporting tooling to consuming apps.
  androidRuntimeClasspath(libs.jetbrains.compose.uiTooling)
}

composeCompiler {
  stabilityConfigurationFiles.add(rootProject.isolated.projectDirectory.file("stability.conf"))
}

compose {
  resources {
    packageOfResClass = androidNamespace
    generateResClass = always
  }
}
