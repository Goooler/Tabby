import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  `kotlin-dsl`
}

java {
  sourceCompatibility = JavaVersion.toVersion(libs.versions.jvmTarget.get())
  targetCompatibility = sourceCompatibility
}

kotlin {
  compilerOptions {
    allWarningsAsErrors = true
    jvmTarget = JvmTarget.fromTarget(libs.versions.jvmTarget.get())
  }
}

fun pluginMarker(plugin: Provider<PluginDependency>) = plugin.map {
  "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version}"
}

dependencies {
  implementation(libs.gradle.dependencies.sorter)
  // Make the shared catalog's type-safe accessors available to convention plugins.
  implementation(files(libs.javaClass.superclass.protectionDomain.codeSource.location))
  implementation(pluginMarker(libs.plugins.android.application))
  implementation(pluginMarker(libs.plugins.android.library))
  implementation(pluginMarker(libs.plugins.android.multiplatform))
  implementation(pluginMarker(libs.plugins.jb.compose))
  implementation(pluginMarker(libs.plugins.kotlin.compose))
  implementation(pluginMarker(libs.plugins.kotlin.multiplatform))
  implementation(pluginMarker(libs.plugins.spotless))

  testImplementation(libs.assertk)
  testImplementation(libs.junit)
}
