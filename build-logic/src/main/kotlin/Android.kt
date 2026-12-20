import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.CompileSdkSpec
import com.android.build.api.dsl.Lint
import org.gradle.accessors.dm.LibrariesForLibs
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType

internal val Project.libs: LibrariesForLibs
  get() = extensions.getByType()

internal val Project.androidNamespace: String
  get() = "com.github.kr328.clash.$name"

internal const val MIN_SDK = 28

internal fun CompileSdkSpec.configureCompileSdk() {
  version = release(37) { minorApiLevel = 2 }
}

internal fun Lint.configureLint() {
  warningsAsErrors = true
  disable += "NewerVersionAvailable"
  disable += "GradleDependency"
  disable += "AndroidGradlePluginVersion"
}

internal fun Project.configureAndroid() {
  extensions.configure<CommonExtension> {
    namespace = androidNamespace
    compileSdk { configureCompileSdk() }
    lint.configureLint()
    defaultConfig.apply {
      minSdk = MIN_SDK
      testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    ndkVersion = "30.0.16248370"
    compileOptions.apply {
      sourceCompatibility(libs.versions.jvmTarget.get())
      targetCompatibility(libs.versions.jvmTarget.get())
    }
  }
}
