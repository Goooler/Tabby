plugins {
  id("tabby.android.library")
}

dependencies {
  api(projects.common)
  api(projects.core)
  api(projects.core.model)
  api(projects.service)

  implementation(libs.androidx.browser)
  implementation(libs.androidx.core)
  implementation(libs.kotlin.coroutine.android)
}
