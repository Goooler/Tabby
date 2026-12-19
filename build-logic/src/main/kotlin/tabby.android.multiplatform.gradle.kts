import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  id("tabby.base")
  id("org.jetbrains.kotlin.multiplatform")
  id("com.android.kotlin.multiplatform.library")
  id("org.jetbrains.kotlin.plugin.compose")
  id("org.jetbrains.compose")
}

kotlin {
  android {
    namespace = androidNamespace
    compileSdk { configureCompileSdk() }
    minSdk = MIN_SDK
    compilerOptions.jvmTarget = JvmTarget.fromTarget(libs.versions.jvmTarget.get())
    androidResources.enable = true
  }

  sourceSets {
    commonMain.dependencies {
      implementation(libs.jetbrains.compose.ui)
      implementation(libs.jetbrains.compose.uiTooling)
      implementation(libs.jetbrains.compose.uiToolingPreview)
      implementation(libs.jetbrains.compose.runtime)
      implementation(libs.jetbrains.compose.foundation)
      implementation(libs.jetbrains.compose.material3)
      implementation(libs.jetbrains.compose.components.resources)
      implementation(libs.jetbrains.androidx.lifecycle.viewmodelCompose)
      implementation(libs.jetbrains.androidx.lifecycle.runtimeCompose)
      implementation(libs.jetbrains.androidx.lifecycle.viewmodelNavigation3)
      implementation(libs.jetbrains.androidx.navigation3.ui)
      implementation(libs.koin.viewModel)
    }
  }

  compilerOptions.optIn.addAll(
    "androidx.compose.foundation.ExperimentalFoundationApi",
    "androidx.compose.material3.ExperimentalMaterial3Api",
  )
}

composeCompiler {
  stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("stability.conf"))
}

compose {
  resources {
    packageOfResClass = androidNamespace
    generateResClass = always
  }
}
