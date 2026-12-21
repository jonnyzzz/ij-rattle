package com.jonnyzzz.rattle

import com.intellij.codeInsight.completion.CompletionType
import com.intellij.lang.Language
import com.intellij.lang.LanguageParserDefinitions
import com.intellij.lang.LanguageStructureViewBuilder
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiBuilderFactory
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.Computable
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.antt.AnttDeclarations
import com.jonnyzzz.rattle.antt.AnttLanguage
import java.io.File
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.random.Random

/** Code is broken most of the time that it is typed, and none of that may fail, lose text or hang. */
class BrokenInputTest : BasePlatformTestCase() {
    private val examples = File("src/test/testData/rattle/rattle/examples").walk()
        .filter { it.extension == "rt" || it.extension == "antt" }.filter { it.length() < 12_000 }.sorted().toList()

    private fun language(file: File): Language = if (file.extension == "rt") RattleLanguage else AnttLanguage

    /** On a thread of its own, with a stack like that of the IDE's threads, so that the test ends even if the parser doesn't. */
    private fun <T> within(seconds: Long, what: String, action: () -> T): T {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "broken input").apply { isDaemon = true } }
        val start = System.nanoTime()
        try {
            return executor.submit(java.util.concurrent.Callable(action)).get(seconds, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            throw AssertionError("It takes over $seconds s: $what")
        } catch (e: ExecutionException) {
            throw AssertionError("${e.cause}: $what", e.cause)
        } finally {
            val time = (System.nanoTime() - start) / 1_000_000
            if (time > 1000) println("Checked in $time ms: $what")
            executor.shutdownNow()
        }
    }

    private fun parse(language: Language, text: String) {
        val definition = LanguageParserDefinitions.INSTANCE.forLanguage(language)
        val tree = ApplicationManager.getApplication().runReadAction(Computable {
            val builder = PsiBuilderFactory.getInstance().createBuilder(definition, definition.createLexer(project), text)
            definition.createParser(project).parse(definition.fileNodeType, builder)
        })
        if (tree.text != text) throw AssertionError("The tree has other text")
        if (language === AnttLanguage) AnttDeclarations.find(text)
    }

    fun testModifierLookahead() {
        val text = "pub ".repeat(200) + "f : A"
        val definition = LanguageParserDefinitions.INSTANCE.forLanguage(AnttLanguage)
        val builder = PsiBuilderFactory.getInstance().createBuilder(definition, definition.createLexer(project), text)
        var reads = 0
        val counted = object : PsiBuilder by builder {
            override fun rawLookup(steps: Int) = builder.rawLookup(steps).also { reads++ }
        }
        definition.createParser(project).parse(definition.fileNodeType, counted)
        assertTrue("Read $reads tokens", reads < text.length * 10)
    }

    /** Inputs that once hung the parser. */
    fun testHangs() {
        for (text in listOf("f : A\n= a\n", "f : A\n=", "a\n".repeat(20_000), "a {\n".repeat(20_000))) within(20, text.take(20)) { parse(AnttLanguage, text) }
        for (text in listOf("#[".repeat(500), "pub(".repeat(500), "#[a] ".repeat(20_000))) within(20, text.take(20)) { parse(RattleLanguage, text) }
    }

    fun testTruncated() {
        for (file in examples) {
            val text = file.readText()
            val step = maxOf(1, text.length / 60)
            within(60, "${file.name}, cut") {
                for (end in 0..text.length step step) {
                    parse(language(file), text.substring(0, end))
                    parse(language(file), text.substring(end))
                }
            }
        }
    }

    fun testDamaged() {
        val pieces = listOf(
            "(", ")", "{", "}", "[", "]", "⦃", "⦄", "{!", "!}", "{-", "-}", "/*", "*/", "\"", "'", "«", "|", "||", "=>", "↦", "λ", ".", "::", "<", ">",
            "#[", "#!", ";", ",", ":", "=", "\n", "\t", "\u0000", "\uD83D", "let ", "match ", "fn ", "impl ", "ghost ", "ensures ", "prove! ", "elim ",
            "record ", "mod _ ", "from ", "use ", "for ", "r#", "r#\"", "b'", "0x", "--", "//",
        )
        for (file in examples) {
            val text = file.readText()
            val random = Random(text.length)
            repeat(60) { round ->
                val damaged = StringBuilder(text)
                repeat(1 + round % 6) {
                    val at = random.nextInt(damaged.length)
                    when (random.nextInt(3)) {
                        0 -> damaged.insert(at, pieces.random(random))
                        1 -> damaged.delete(at, minOf(damaged.length, at + 1 + random.nextInt(30)))
                        else -> damaged.setCharAt(at, damaged[random.nextInt(damaged.length)])
                    }
                }
                within(20, "${file.name}, round $round") { parse(language(file), damaged.toString()) }
            }
        }
    }

    /** Each is of some 100 KB or more, so what takes quadratic time takes too long, and what recurses for each piece fails. */
    fun testExtreme() {
        val rattle = listOf(
            "(", "{", "[", ")", "}", "|", "|| ", "|a", "#[", "#![", "<", "fn f(", "fn f<", "fn f() {", "impl A {", "mod m {", "match x {", "match x { a => ",
            "match x { a => 1, ", "a => b, ", "let x = ", "let (", "if let Some(", "ghost { ", "ghost x: { ", "ensures { ", "ensures { (", "fn f() ensures { ",
            "prove! { ", "struct A { a: ", "enum E { A { ", "a.", "a::", "&", "/*", "\"", "'", "r#\"", "pub ", "unsafe ", "const ", "macro_rules! m { ", "for x in ", "for<", "use a::{",
        )
        val antt = listOf(
            "(", "{", "[", "⦃", "{!", ")", "]", "{-", "\"", "«", "λ ", "λ (", "λ x. ", "let x = ", "let x = a in ", "elim [ ", "elim [ a ↦ ", "| a ↦ b ", "[ a ", "a ", "a\n", "a {",
            "a {\n", "a : ", "a : A\n", "a :\n ", "mod _ where\n", "record R where\n", "data D (", "from a use ", "from a use b\n", "a.", "(a b ", "(a : ", "{a = ", "pub ", "x = \n", "f x = (\n", "do ", "↦ ",
        )
        for ((language, seeds) in listOf(RattleLanguage to rattle, AnttLanguage to antt)) for (seed in seeds) {
            within(20, "'${seed.trim()}' again and again in ${language.id}") { parse(language, seed.repeat(100_000 / seed.length)) }
        }
        within(20, "a long match") { parse(RattleLanguage, "fn f() { match x { " + "A => 1,\n".repeat(20_000) + "} }") }
        within(20, "steps to the right") { parse(AnttLanguage, (0..1500).joinToString("") { " ".repeat(it) + "a$it : A\n" }) }
    }

    fun testEditorOnExtremeCode() {
        for ((name, seed) in listOf(
            "a.antt" to "a ", "b.antt" to "a.", "c.antt" to "let x = a in ", "d.antt" to "a\n", "e.antt" to "f : A\nf x = x\n", "f.antt" to "(a : A) → ",
            "a.rt" to "a ", "b.rt" to "a.", "c.rt" to "let x = a; ", "d.rt" to "fn f(x: u8) { x }\n", "e.rt" to "match x { a => ", "f.rt" to "#[a] ",
        )) {
            myFixture.configureByText(name, seed.repeat(30_000 / seed.length))
            val start = System.nanoTime()
            myFixture.doHighlighting()
            val time = (System.nanoTime() - start) / 1_000_000
            println("Checked highlighting of '${seed.trim()}' in $name: $time ms")
            assertTrue("'${seed.trim()}' in $name takes $time ms", time < 10_000)
        }
    }

    /** All that the editor does with a file, at some places where typing may have come to. */
    fun testEditorOnBrokenCode() {
        myFixture.testDataPath = "src/test/testData"
        myFixture.copyDirectoryToProject("rattle/rattle/examples/chunks", "chunks")
        for (path in listOf("chunks/src/lib.rt", "chunks/specs/Lib.antt", "chunks/proofs/Halves.antt")) {
            myFixture.configureFromTempProjectFile(path)
            val text = myFixture.editor.document.text
            for (part in 1..12) {
                val end = text.length * part / 13
                WriteCommandAction.runWriteCommandAction(project) { myFixture.editor.document.setText(text.substring(0, end)) }
                myFixture.editor.caretModel.moveToOffset(end)
                val start = System.nanoTime()
                myFixture.doHighlighting()
                myFixture.complete(CompletionType.BASIC)
                myFixture.lookup?.let { com.intellij.codeInsight.lookup.LookupManager.getInstance(project).hideActiveLookup() }
                val model = (LanguageStructureViewBuilder.getInstance().getStructureViewBuilder(myFixture.file) as TreeBasedStructureViewBuilder).createStructureViewModel(null)
                model.root.children.forEach { it.children }
                Disposer.dispose(model)
                myFixture.breadcrumbsAtCaret
                val seconds = (System.nanoTime() - start) / 1_000_000_000
                assertTrue("$path, cut at $end, takes $seconds s", seconds < 10)
            }
        }
    }
}
