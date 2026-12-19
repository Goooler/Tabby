import com.diffplug.spotless.FormatterFunc
import com.diffplug.spotless.FormatterStep
import com.diffplug.spotless.Lint
import com.squareup.cash.grammar.KotlinLexer
import com.squareup.cash.grammar.KotlinParser
import com.squareup.parse.AlreadyOrderedException
import com.squareup.sort.kotlin.KotlinSorter
import java.io.File
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeText
import org.antlr.v4.runtime.CharStreams
import org.antlr.v4.runtime.CommonTokenStream
import org.antlr.v4.runtime.Token

internal fun forbidStarImports(): FormatterStep =
  FormatterStep.create("forbidStarImports", 1) { StarImportLint }

private object StarImportLint : FormatterFunc {
  override fun apply(unix: String) = unix

  override fun lint(content: String, file: File): List<Lint> {
    if ('*' !in content) return emptyList()

    // Use the sorter's Kotlin grammar to ignore comments and strings. Only parse the imports.
    val lexer = KotlinLexer(CharStreams.fromString(content)).apply { removeErrorListeners() }
    val tokens = CommonTokenStream(lexer)
    while (tokens.LA(1) != KotlinLexer.IMPORT) {
      if (tokens.LA(1) == Token.EOF) return emptyList()
      tokens.consume()
    }
    val parser = KotlinParser(tokens).apply { removeErrorListeners() }
    return parser.importList().importHeader().mapNotNull { header ->
      if (header.MULT() == null) return@mapNotNull null
      val line = header.start.line
      Lint.atLine(
        line,
        "star-import",
        "${file.toPath().toUri()}:$line Replace import ${header.identifier().text}.* with explicit imports.",
      )
    }
  }
}

internal fun sortDependencies(): FormatterStep =
  FormatterStep.create("sortDependencies", 1) {
    FormatterFunc { source ->
      if ("dependencies" !in source) return@FormatterFunc source
      // KotlinSorter requires a path. Spotless may already have changed the in-memory source.
      val script = createTempFile("tabby-spotless-", ".gradle.kts")
      try {
        script.writeText(source)
        KotlinSorter.of(script, lineSeparator = "\n").rewritten()
      } catch (_: AlreadyOrderedException) {
        source
      } finally {
        script.deleteIfExists()
      }
    }
  }
