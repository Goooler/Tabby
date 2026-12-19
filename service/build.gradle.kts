plugins {
  id("tabby.android.library")
}

dependencies {
  api(projects.service.database)
  api(projects.service.remote)

  implementation(projects.common)
  implementation(projects.core)
  implementation(projects.core.model)
  implementation(libs.androidx.core)
  implementation(libs.kotlin.coroutine.android)
  implementation(libs.rikkax.multiprocess)

  testImplementation(libs.bundles.test)
}
