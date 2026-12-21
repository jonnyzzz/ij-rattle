package com.jonnyzzz.rattle

import com.intellij.lang.Language
import com.intellij.lang.LanguageParserDefinitions
import com.intellij.lang.PsiBuilderFactory
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.IdempotenceChecker
import com.jonnyzzz.rattle.antt.AnttDeclarations
import com.jonnyzzz.rattle.antt.AnttLanguage
import com.jonnyzzz.rattle.psi.AnttScope
import com.jonnyzzz.rattle.psi.ReferenceElement
import java.io.File

/**
 * Four times the text may take some four times as long. What takes quadratic time takes 16 times as long, on a slow computer as on a
 * fast one, so the tests compare the times of two sizes.
 */
class PerformanceTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        // Only tests compute cached values again at random, to compare them, and that takes longer the bigger a file is
        IdempotenceChecker.disableRandomChecksUntil(testRootDisposable)
    }

    private fun example(extension: String, size: Int): String {
        val text = File("src/test/testData/rattle/rattle/examples").walk().filter { it.extension == extension }.sorted().joinToString("\n") { it.readText() }
        return text.repeat(size / text.length + 1).take(size)
    }

    private fun parse(language: Language, text: String) {
        val definition = LanguageParserDefinitions.INSTANCE.forLanguage(language)
        val builder = PsiBuilderFactory.getInstance().createBuilder(definition, definition.createLexer(project), text)
        assertEquals(text.length, definition.createParser(project).parse(definition.fileNodeType, builder).textLength)
    }

    /** The best of three times in ms, since other programs only ever make it slower. */
    private fun time(action: () -> Unit): Double = (1..3).minOf {
        val start = System.nanoTime()
        action()
        (System.nanoTime() - start) / 1e6
    }

    private fun checkGrowth(what: String, size: Int, limit: Int, growth: Int = 9, action: (Int) -> Unit) {
        val small = time { action(size) }
        val big = time { action(4 * size) }
        println("Checked $what: ${small.toInt()} ms, and ${big.toInt()} ms for four times as much")
        assertTrue("$what takes $big ms", big < limit)
        // Times this short say little about growth
        if (big > 100) assertTrue("$what takes $small ms, and $big ms for four times as much", big < growth * small)
    }

    /** Rattle's biggest file has 2.8 MB. */
    fun testBigFile() {
        for (language in listOf(RattleLanguage, AnttLanguage)) {
            val text = example(if (language === AnttLanguage) "antt" else "rt", 3_000_000)
            checkGrowth("the parser for ${language.id}", text.length / 4, 10_000) { parse(language, text.take(it)) }
        }
        val text = example("antt", 3_000_000)
        checkGrowth("the index for AnTT", text.length / 4, 5_000) { AnttDeclarations.find(text.take(it)) }
    }

    fun testBigFileInEditor() {
        for (extension in listOf("rt", "antt")) {
            var file = 0
            // The four parts of this text differ
            checkGrowth("highlighting of .$extension", 50_000, 30_000, 12) {
                myFixture.configureByText("a${file++}.$extension", example(extension, it))
                myFixture.doHighlighting()
            }
        }
    }

    /** Each took quadratic time once, or is close to what did. */
    fun testRepeatedCode() {
        val seeds = listOf(
            AnttLanguage to listOf("-- a\n", "pub ", "pub\n", "1_0_", "«", "a ", "a\n", "a.", "a {\n", "a : A\n", "(a ", "(a : A) → ", "let x = a in ", "λ x. ", "f x = x\n", "from a use b\n"),
            RattleLanguage to listOf("a ", "a.", "#[", "#[a] ", "pub(", "pub ", "let x = a; ", "match x { a => ", "a => b, ", "fn f(x: u8) { x }\n", "|a", "r#\""),
        )
        for ((language, texts) in seeds) for (seed in texts) {
            checkGrowth("'${seed.trim()}' in ${language.id}", 50_000, 10_000) {
                val text = seed.repeat(it / seed.length)
                parse(language, text)
                if (language === AnttLanguage) AnttDeclarations.find(text)
            }
        }
    }

    /** Each use of a variable once went over all that stands in front of it. */
    fun testManyVariables() {
        for ((extension, code) in listOf<Pair<String, (Int) -> String>>(
            "rt" to { n -> "fn f() {\n" + (0..n).joinToString("") { "    let x$it = x${maxOf(0, it - 1)};\n" } + "}\n" },
            "antt" to { n -> "f : A\nf =\n" + (0..n).joinToString("") { "    let x$it = x${maxOf(0, it - 1)} in\n" } + "    x0\n" },
            "antt" to { n -> (0..n).joinToString("") { "f$it : A\nf$it x = f${maxOf(0, it - 1)} x\n" } },
        )) {
            var file = 0
            checkGrowth("variables in .$extension", 2500, 30_000) {
                // Without the editor, whose own work grows faster than the text
                val names = PsiTreeUtil.findChildrenOfType(myFixture.configureByText("v${file++}.$extension", code(it)), ReferenceElement::class.java)
                for (name in names) {
                    name.reference.resolve()
                    if (extension == "antt") AnttScope.variable(name)
                }
            }
        }
    }

    /** Each name of a list once went over all the names in front of it. */
    fun testLongImports() {
        myFixture.addFileToProject("lib/antt-project.json", """{"name": "lib"}""")
        var file = 0
        checkGrowth("a list of imports", 1500, 30_000) { n ->
            val i = file++
            myFixture.addFileToProject("lib/src/Deep$i.antt", (0..n).joinToString("") { "pub n$it : A\n" })
            myFixture.addFileToProject("lib/src/All$i.antt", "pub from lib.Deep$i use ${(0..n).joinToString { "n$it" }}\n")
            val text = "from lib.All$i use ${(0..n).joinToString { "n$it" }}\nf : A\nf = n0 n$n\n"
            for (name in PsiTreeUtil.findChildrenOfType(myFixture.configureByText("i$i.antt", text), ReferenceElement::class.java)) {
                val target = name.reference.resolve()?.containingFile?.name
                if (name.text.startsWith("n")) assertEquals("Deep$i.antt", target)
            }
        }
    }
}
