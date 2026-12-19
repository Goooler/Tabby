import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
  id("tabby.spotless")
}

tasks.withType<KotlinCompile>().configureEach {
  compilerOptions {
    allWarningsAsErrors = true
    jvmTarget = JvmTarget.fromTarget(libs.versions.jvmTarget.get())
    freeCompilerArgs.add("-Xcontext-sensitive-resolution")
  }
}
