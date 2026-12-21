package com.jonnyzzz.rattle

import com.intellij.lang.LanguageParserDefinitions
import com.intellij.lang.PsiBuilderFactory
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Computable
import com.intellij.psi.TokenType
import com.intellij.lang.ASTNode
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.antt.AnttDeclarations
import com.jonnyzzz.rattle.antt.AnttElements
import com.jonnyzzz.rattle.antt.AnttLanguage
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText

/** Runs the parsers on Rattle's own sources: on all if the build is told where they are, or else on the examples here. */
class SourcesParserTest : BasePlatformTestCase() {
    fun testParsers() {
        val root = System.getProperty("rattle.sources") ?: "src/test/testData/rattle"
        val files = Files.walk(Path.of(root)).use { paths ->
            paths.filter { (it.extension == "rt" || it.extension == "antt" && "/mathlib/" !in it.toString()) && Files.isRegularFile(it) }.toList()
        }
        val slowest = java.util.concurrent.ConcurrentHashMap<Path, Long>()
        val pool = java.util.concurrent.ForkJoinPool(6)
        val problems = pool.submit(java.util.concurrent.Callable {
            files.parallelStream().map { file ->
                val start = System.nanoTime()
                val error = ApplicationManager.getApplication().runReadAction(Computable { error(file) })
                slowest[file] = (System.nanoTime() - start) / 1_000_000
                error?.let { "$file: $it" }
            }.filter { it != null }.toList()
        }).get()
        pool.shutdown()
        println("Checked ${files.size} files with the parsers, ${problems.size} with problems")
        slowest.entries.sortedByDescending { it.value }.take(5).forEach { println("Checked slowest ${it.value} ms ${it.key}") }
        problems.forEach { println("PROBLEM $it") }
        // Rattle tests its own syntax errors, and the kernel's `.core.antt` files have brackets that AnTT reads as names
        assertEmpty(problems.filterNot { "/tests/errors/" in it!! || ".core.antt: " in it })
    }

    /** The index lists declarations without this parser, and has to find all that this one does. */
    private fun missed(tree: ASTNode, text: String): String? {
        val listed = AnttDeclarations.find(text).associateBy { it.offset }
        val nodes = ArrayDeque<ASTNode>(listOf(tree))
        while (nodes.isNotEmpty()) {
            val node = nodes.removeLast()
            if (node.elementType === AnttElements.DECLARED_NAME) {
                val found = listed[node.startOffset]
                val isField = node.treeParent.treeParent.elementType === AnttElements.RECORD
                if (found == null || found.isField != isField) return "the index has ${found?.isField} for '${node.text}' at ${node.startOffset}, field: $isField"
            }
            nodes.addAll(node.getChildren(null))
        }
        return null
    }

    /** Declarations, fields and equations over several lines, as in Rattle's `Statics.antt` and `Layouts.antt`. */
    fun testIndexOfLongDeclarations() {
        val text = """
            |record IsLaidOut {A : Type 0} (terms : List Term)
            |    (next : Context → A) : Type 0 where
            |  environment : Environment
            |  has_environment :
            |      instantiate declarations (record { count = 0; terms = terms })
            |        ≡ environment
            |
            |mod _ (world : World) where
            |  abbrev pub show_in_order : (witnesses : List Ty) (traits : List ℕ) → Bool
            |  show_in_order [] [] = true
            |  show_in_order (witness ∷ witnesses) (trait ∷ traits) =
            |      is_this trait && show_in_order witnesses traits
            |
            |pub body_reads_the_slot :
            |    (lang : LangItems) (index : ℕ)
            |    → index ≡ index
            |body_reads_the_slot _ is = rw is
        """.trimMargin()
        assertEquals(null, error(AnttLanguage, text))
        assertEquals(
            listOf("IsLaidOut", "environment", "has_environment", "show_in_order", "body_reads_the_slot"),
            AnttDeclarations.find(text).map { it.name },
        )
    }

    private fun error(file: Path): String? = error(if (file.extension == "rt") RattleLanguage else AnttLanguage, file.readText())

    private fun error(language: com.intellij.lang.Language, text: String): String? {
        val definition = LanguageParserDefinitions.INSTANCE.forLanguage(language)
        val builder = PsiBuilderFactory.getInstance().createBuilder(definition, definition.createLexer(project), text)
        val tree = definition.createParser(project).parse(definition.fileNodeType, builder)
        if (tree.textLength != text.length) return "The tree has ${tree.textLength} of ${text.length} characters"
        if (language === AnttLanguage) missed(tree, text)?.let { return it }
        val nodes = ArrayDeque<ASTNode>(listOf(tree))
        while (nodes.isNotEmpty()) {
            val node = nodes.removeLast()
            if (node.elementType === TokenType.ERROR_ELEMENT) {
                val line = text.substring(0, node.startOffset).count { it == '\n' } + 1
                val near = text.substring(maxOf(0, node.startOffset - 40), minOf(text.length, node.startOffset + 20)).replace('\n', ' ')
                return "error at line $line: ${(node as com.intellij.psi.PsiErrorElement).errorDescription} near '$near'"
            }
            // The first error in the file is the one to tell
            nodes.addAll(node.getChildren(null).reversed())
        }
        return null
    }
}
