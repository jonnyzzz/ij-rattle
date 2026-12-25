package com.jonnyzzz.rattle

import com.intellij.formatting.service.FormattingServiceUtil
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.io.FileUtil
import com.intellij.psi.codeStyle.CodeStyleManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.CodeInsightFixtureTestCase
import com.intellij.testFramework.builders.ModuleFixtureBuilder
import com.jonnyzzz.rattle.features.SourceFormatter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/** With scripts in place of the formatters, which aren't there on the computers that run the tests. */
class FormatTest : CodeInsightFixtureTestCase<ModuleFixtureBuilder<*>>() {
    private val tools = mutableMapOf<String, File>()
    private val messages get() = errors.toString().lines().filter { "isn't formatted" in it }

    // Without a window, the IDE prints the errors that it would show
    private val errors = ByteArrayOutputStream()
    private val realErrors = System.err

    override fun setUp() {
        super.setUp()
        SourceFormatter.find = { tools[it] }
        System.setErr(PrintStream(errors, true))
    }

    override fun tearDown() {
        try {
            System.setErr(realErrors)
            SourceFormatter.find = SourceFormatter.Companion::inPath
        } catch (problem: Throwable) {
            addSuppressedException(problem)
        } finally {
            super.tearDown()
        }
    }

    private fun tool(name: String, script: String) {
        val file = File(FileUtil.createTempDirectory("tools", null), name)
        file.writeText("#!/bin/sh\n$script\n")
        file.setExecutable(true)
        tools[name] = file
    }

    private fun format(path: String, text: String): String {
        myFixture.configureFromExistingVirtualFile(myFixture.addFileToProject(path, text).virtualFile)
        WriteCommandAction.runWriteCommandAction(project) { CodeStyleManager.getInstance(project).reformatText(myFixture.file, 0, myFixture.file.textLength) }
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        return myFixture.editor.document.text
    }

    /** `antt` finds the operators of the project by the path of the file. */
    fun testAnttGetsTheFileItself() {
        tool("antt", """[ "${'$'}1 ${'$'}2" = "fmt --stdout" ] || exit 9
            echo "-- ${'$'}3"; cat "${'$'}3"""".trimIndent())
        val text = format("p/src/A.antt", "a : A\n")
        assertEquals("-- ${myFixture.file.virtualFile.path}\na : A\n", text)
    }

    fun testRattleGetsACopy() {
        tool("rattle_format", """[ ${'$'}# = 1 ] || exit 9
            echo "fn main() {}" > "${'$'}1"""".trimIndent())
        assertEquals("fn main() {}\n", format("src/main.rt", "fn  main( ) { }\n"))
        assertEmpty(messages)
    }

    fun testTheAction() {
        tool("rattle_format", "echo 'fn main() {}' > \"${'$'}1\"")
        myFixture.configureFromExistingVirtualFile(myFixture.addFileToProject("src/main.rt", "fn  main( ) { }\n").virtualFile)
        myFixture.performEditorAction("ReformatCode")
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertEquals("fn main() {}\n", myFixture.editor.document.text)
    }

    fun testRefused() {
        tool("rattle_format", "echo \"error: ${'$'}1: line 1: expected <name>\" >&2; exit 1")
        assertEquals("fn (\n", format("src/main.rt", "fn (\n"))
        assertEquals("main.rt isn't formatted: error: main.rt: line 1: expected &lt;name&gt;", messages.single())
    }

    fun testNoOutput() {
        tool("antt", "exit 0")
        assertEquals("a : A\n", format("A.antt", "a : A\n"))
        assertEquals(1, messages.size)
    }

    fun testNoTools() {
        val text = "fn  main( ) { }\n"
        assertEquals(text, format("src/main.rt", text))
        assertFalse(FormattingServiceUtil.findService(myFixture.file, true, true) is SourceFormatter)
        assertEmpty(messages)
    }

    /** The kernel's own files have no canonical layout. */
    fun testCore() {
        tool("antt", "echo changed")
        assertEquals("a : A\n", format("A.core.antt", "a : A\n"))
        assertEmpty(messages)
    }

    fun testNoBazelInSafeMode() {
        tool("bazel", "exit 1")
        myFixture.addFileToProject("rattle/MODULE.bazel", "")
        myFixture.addFileToProject("rattle/tools/format/cli/BUILD.bazel", "")
        // IntelliJ trusts all projects by default in headless tests.
        val previous = System.setProperty("idea.trust.headless.disabled", "false")
        try {
            assertFalse(TrustedProjects.isProjectTrusted(project))
            val text = "fn  main( ) { }\n"
            assertEquals(text, format("rattle/src/main.rt", text))
            assertEmpty(messages)
            assertFalse(FormattingServiceUtil.findService(myFixture.file, true, true) is SourceFormatter)
        } finally {
            if (previous == null) System.clearProperty("idea.trust.headless.disabled")
            else System.setProperty("idea.trust.headless.disabled", previous)
        }
    }

    /** Rattle's own repository can build its formatter. */
    fun testBazelInRattlesRepository() {
        tool("bazel", """[ "${'$'}1 ${'$'}2 ${'$'}3" = "run //tools/format/cli:rattle_format --" ] || exit 9
            echo "// from ${'$'}(basename "${'$'}(pwd)")" > "${'$'}4"""".trimIndent())
        myFixture.addFileToProject("rattle/MODULE.bazel", "")
        val other = format("rattle/a/src/lib.rt", "fn a() {}\n")
        assertEquals("fn a() {}\n", other)
        myFixture.addFileToProject("rattle/tools/format/cli/BUILD.bazel", "")
        assertEquals("// from rattle\n", format("rattle/a/src/b.rt", "fn a() {}\n"))
        assertEmpty(messages)
    }
}
