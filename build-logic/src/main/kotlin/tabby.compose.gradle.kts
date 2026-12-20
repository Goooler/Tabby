plugins {
  id("org.jetbrains.kotlin.plugin.compose")
  id("org.jetbrains.compose")
}

dependencies {
  add("lintChecks", libs.compose.lint.checks)
}
