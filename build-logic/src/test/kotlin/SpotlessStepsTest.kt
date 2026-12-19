import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.each
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import java.io.File
import org.junit.Test

class SpotlessStepsTest {
  private val script = File("build.gradle.kts")

  @Test
  fun reportsOnlyRealStarImportsWithLineNumbers() {
    val source =
      """
      |@file:Suppress("unused")
      |/* /* nested */ import ignored.* */
      |package tabby
      |import example.First as Alias
      |import example.one.* // trailing comment
      |
      |import example.two.*; /* comment */
      """
        .trimMargin()
    val step = forbidStarImports()
    for (file in listOf(File("Sample.kt"), script)) {
      val lints = step.lint(source, file).orEmpty()
      assertThat(lints.map { it.lineStart }).containsExactly(5, 7)
      assertThat(lints.map { it.shortCode }).each { it.isEqualTo("star-import") }
      assertThat(lints.first().detail).contains("example.one.*")
      assertThat(step.format(source, file)).isEqualTo(source)
    }
  }

  @Test
  fun ignoresCommentsAndRawStringsWithoutImports() {
    val source = "// import ignored.*\nval example = \"\"\"\nimport ignored.*\n\"\"\""
    assertThat(forbidStarImports().lint(source, script).orEmpty()).isEmpty()
  }

  @Test
  fun sortsGradleAndMultiplatformDependenciesByConfigurationAndNotation() {
    val step = sortDependencies()
    for (block in listOf("dependencies", "commonMain.dependencies")) {
      val source =
        """
        |$block {
        |  implementation(libs.koin.core)
        |  implementation(projects.common)
        |  api(libs.kermit)
        |}
        """
          .trimMargin()
      val expected =
        """
        |$block {
        |  api(libs.kermit)
        |
        |  implementation(projects.common)
        |  implementation(libs.koin.core)
        |}
        """
          .trimMargin()
      assertThat(step.format(source, script)).isEqualTo(expected)
      assertThat(step.format(expected, script)).isEqualTo(expected)
    }
  }

  @Test
  fun keepsConcordArtifactsAfterRegularDependenciesWhenSorting() {
    val source =
      """
      |dependencies {
      |  implementation(libs.bytesize)
      |  implementation(libs.androidx.core)
      |  addConcordArtifacts(concord)
      |}
      """
        .trimMargin()
    val expected =
      """
      |dependencies {
      |  implementation(libs.androidx.core)
      |  implementation(libs.bytesize)
      |
      |  addConcordArtifacts(concord)
      |}
      """
        .trimMargin()
    assertThat(sortDependencies().format(source, script)).isEqualTo(expected)
  }
}
