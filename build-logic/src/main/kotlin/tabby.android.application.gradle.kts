plugins {
  id("tabby.base")
  id("com.android.application")
  id("org.jetbrains.kotlin.plugin.compose")
  id("org.jetbrains.compose")
}

configureAndroid()

dependencies {
  lintChecks(libs.compose.lint.checks)
}
