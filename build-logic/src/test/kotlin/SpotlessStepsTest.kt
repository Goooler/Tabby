import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
      assertEquals(listOf(5, 7), lints.map { it.lineStart })
      assertTrue(lints.all { it.shortCode == "star-import" })
      assertTrue(lints.first().detail.contains("example.one.*"))
      assertEquals(source, step.format(source, file))
    }
  }

  @Test
  fun ignoresCommentsAndRawStringsWithoutImports() {
    val source = "// import ignored.*\nval example = \"\"\"\nimport ignored.*\n\"\"\""
    assertTrue(forbidStarImports().lint(source, script).orEmpty().isEmpty())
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
      assertEquals(expected, step.format(source, script))
      assertEquals(expected, step.format(expected, script))
    }
  }

  @Test
  fun retainsDynamicConcordArtifactsWhenSorting() {
    val source =
      """
      |dependencies {
      |  implementation(libs.bytesize)
      |  implementation(libs.androidx.core)
      |  for ((archive, _) in concordPlatforms.values) {
      |    concord(variantOf(archive) { artifactType("zip") })
      |  }
      |}
      """
        .trimMargin()
    val expected =
      """
      |dependencies {
      |  for ((archive, _) in concordPlatforms.values) {
      |    concord(variantOf(archive) { artifactType("zip") })
      |  }
      |
      |  implementation(libs.androidx.core)
      |  implementation(libs.bytesize)
      |}
      """
        .trimMargin()
    assertEquals(expected, sortDependencies().format(source, script))
  }
}
