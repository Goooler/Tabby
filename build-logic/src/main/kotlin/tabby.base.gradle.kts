import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
  id("com.diffplug.spotless")
}

tasks.withType<KotlinCompile>().configureEach {
  compilerOptions {
    allWarningsAsErrors = true
    jvmTarget = JvmTarget.fromTarget(libs.versions.jvmTarget.get())
    freeCompilerArgs.add("-Xcontext-sensitive-resolution")
  }
}

spotless {
  kotlin {
    target("src/**/*.kt", "build-logic/src/**/*.kt")
    ktfmt(libs.ktfmt.get().version).googleStyle()
  }
  kotlinGradle {
    target("*.gradle.kts", "build-logic/*.gradle.kts", "build-logic/src/**/*.gradle.kts")
    ktfmt(libs.ktfmt.get().version).googleStyle()
  }
}
