pluginManagement {
  includeBuild("build-logic")
  repositories {
    google {
      mavenContent {
        includeGroupAndSubgroups("androidx")
        includeGroupAndSubgroups("com.android")
        includeGroupAndSubgroups("com.google")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
  repositories {
    google {
      mavenContent {
        includeGroupAndSubgroups("androidx")
        includeGroupAndSubgroups("com.android")
        includeGroupAndSubgroups("com.google")
      }
    }
    mavenCentral()
    exclusiveContent {
      forRepository {
        ivy {
          name = "Concord"
          url = uri("https://github.com/Goooler/concord/releases/download")
          patternLayout { artifact("[revision]/[artifact].[ext]") }
          metadataSources { artifact() }
        }
      }
      filter { includeGroup("io.github.goooler.concord") }
    }
  }
}

plugins {
  id("com.gradle.develocity") version "4.6.2"
}

develocity {
  buildScan {
    termsOfUseUrl = "https://gradle.com/help/legal-terms-of-use"
    termsOfUseAgree = "yes"
    val isCI = providers.environmentVariable("CI").isPresent
    publishing.onlyIf { isCI }
  }
}

rootProject.name = "Tabby"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

enableFeaturePreview("STABLE_CONFIGURATION_CACHE")

include(
  ":androidApp",
  ":core",
  ":core:model",
  ":service",
  ":service:database",
  ":service:remote",
  ":common",
  ":glue",
  ":ui",
  ":ui:crash",
  ":ui:home",
  ":ui:log",
  ":ui:proxy",
  ":ui:profile",
  ":ui:settings",
)
