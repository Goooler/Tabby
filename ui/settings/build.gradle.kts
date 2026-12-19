plugins {
  id("tabby.android.multiplatform")
  alias(libs.plugins.kotlin.serialization)
}

kotlin {
  jvm()
  android { withHostTest {} }
  sourceSets {
    commonTest.dependencies {
      implementation(kotlin("test"))
      implementation(libs.assertk)
      implementation(libs.kotlin.coroutine.test)
    }
    named("androidHostTest") { dependencies { implementation(libs.junit) } }
    jvmTest.dependencies { implementation(libs.junit) }
    commonMain.dependencies {
      implementation(projects.common)
      implementation(projects.core.model)

      implementation(projects.ui)

      implementation(libs.composePreference)
      implementation(libs.reorderable)
    }
    androidMain.dependencies {
      implementation(projects.glue)
    }
  }
}
