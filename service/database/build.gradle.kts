plugins {
  id("tabby.android.library")
  alias(libs.plugins.ksp)
}

dependencies {
  implementation(projects.common)
  implementation(projects.core)
  implementation(libs.androidx.room.runtime)
  implementation(libs.kotlin.coroutine.android)

  ksp(libs.androidx.room.compiler)
}
