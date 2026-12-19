plugins {
  id("tabby.android.multiplatform")
  alias(libs.plugins.kotlin.serialization)
}

kotlin {
  android { withHostTest {} }
  sourceSets {
    commonMain.dependencies {
      implementation(projects.ui)
      implementation(libs.bundles.ktor.client)
      implementation(libs.composePreference)
      implementation(libs.kotlin.serialization.json)
      implementation(libs.ktor.client.content.negotiation)
      implementation(libs.ktor.client.serialization.json)
      implementation(libs.semver)
    }
    androidMain.dependencies {
      implementation(projects.glue)
    }
    named("androidHostTest") {
      dependencies {
        implementation(libs.assertk)
        implementation(libs.bundles.test)
      }
    }
  }
}
