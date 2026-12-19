plugins {
  id("tabby.android.multiplatform")
}

kotlin {
  sourceSets {
    commonMain.dependencies {
      api(libs.kermit)
      api(libs.koin.core)

      implementation(libs.kotlin.coroutine.core)
    }
    androidMain.dependencies {
      implementation(libs.androidx.core)
    }
  }
}

compose {
  resources {
    publicResClass = true
  }
}
