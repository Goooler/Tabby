plugins {
  id("tabby.android.library")
  alias(libs.plugins.kotlin.parcelize)
  alias(libs.plugins.ksp)
}

dependencies {
  api(libs.kaidl.runtime)

  implementation(projects.core)
  implementation(projects.core.model)
  implementation(libs.kotlin.coroutine.android)

  ksp(libs.kaidl.compiler)
}
