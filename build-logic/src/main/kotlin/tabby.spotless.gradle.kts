plugins {
  id("com.diffplug.spotless")
}

val isRoot = isolated == isolated.rootProject
val ktfmtVersion = libs.ktfmt.get().version

spotless {
  kotlin {
    target(if (isRoot) "build-logic/src/**/*.kt" else "src/**/*.kt")
    addStep(forbidStarImports())
    ktfmt(ktfmtVersion).googleStyle()
  }
  kotlinGradle {
    if (isRoot) {
      target("*.gradle.kts", "build-logic/*.gradle.kts", "build-logic/src/**/*.gradle.kts")
    } else {
      target("*.gradle.kts")
    }
    addStep(forbidStarImports())
    addStep(sortDependencies())
    ktfmt(ktfmtVersion).googleStyle()
  }
}
