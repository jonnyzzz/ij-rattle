package com.jonnyzzz.rattle

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.process.CapturingProcessRunner
import com.intellij.psi.PsiElement
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.run.SourceRunConfiguration
import com.jonnyzzz.rattle.run.SourceRunMarkers

/** `|` is where the user clicks. */
class RunTest : BasePlatformTestCase() {
    private val library = "rattle_library(\n    name = \"lib\",\n    deps = [\"//library/std\"],\n)\n"

    private fun project(build: String) {
        myFixture.addFileToProject("MODULE.bazel", "")
        myFixture.addFileToProject("a/b/BUILD.bazel", build)
    }

    private fun open(path: String, text: String): PsiElement {
        val file = myFixture.addFileToProject(path, text.replace("|", ""))
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        return file.findElementAt(text.indexOf('|'))!!
    }

    private fun command(path: String, text: String): String? {
        val element = open(path, text)
        val found = ConfigurationContext(element).configuration?.configuration as? SourceRunConfiguration
        assertEquals("The icon and the menu", found != null, SourceRunMarkers().getInfo(element) != null)
        return found?.let { it.command + " in " + it.folder.removePrefix("/src").ifEmpty { "/" } }
    }

    fun testMain() {
        project("rattle_binary(name = \"tool\")")
        assertEquals("bazel run //a/b:tool in /", command("a/b/src/main.rt", "fn |main() {}"))
    }

    fun testTest() {
        project("$library\nrattle_test(\n    name = \"lib_test\",\n    crate = \":lib\",\n)\n")
        assertEquals("bazel test //a/b:lib_test in /", command("a/b/src/lib.rt", "#[test]\nfn |works() {}"))
    }

    fun testContract() {
        project(library)
        assertEquals("bazel run //a/b:lib.dev -- --only expr-impl-UnOp-eval in /", command("a/b/src/expr.rt", "impl UnOp {\n    fn |eval(&self)\n        requires { a ≡ b }\n    {}\n}"))
        assertNull(command("a/b/src/other.rt", "fn |plain() {}"))
    }

    fun testProofsOfACrate() {
        project(library)
        myFixture.addFileToProject("a/b/src/lib.rt", "")
        assertEquals("bazel run //a/b:lib.dev in /", command("a/b/proofs/Lib.antt", "-- About\n|a : A\na = b"))
    }

    fun testAnttProject() {
        myFixture.addFileToProject("p/antt-project.json", "{\"name\": \"P\"}")
        assertEquals("antt check --allow-holes src/Data/List.antt in /p", command("p/src/Data/List.antt", "|a : A\na = b"))
        assertEquals("antt check src in /p", command("p/src/Lib.antt", "|mod Data"))
    }

    /** Only the start of an AnTT file has the icon. */
    fun testOneIcon() {
        myFixture.addFileToProject("p/antt-project.json", "{\"name\": \"P\"}")
        assertNull(SourceRunMarkers().getInfo(open("p/src/A.antt", "a : A\na = |b")))
    }

    fun testNoTarget() {
        project("rattle_binary(name = \"one\")\nrattle_binary(name = \"two\")")
        assertNull(command("a/b/src/main.rt", "fn |main() {}"))
        assertNull(command("c.rt", "fn |main() {}"))
        assertNull(command("c.antt", "|a : A"))
    }

    /** What is commented out is no target. */
    fun testComments() {
        project("# rattle_binary(name = \"old\")\nrattle_binary(name = \"new\")")
        assertEquals("bazel run //a/b:new in /", command("a/b/src/main.rt", "fn |main() {}"))
    }

    fun testItRuns() {
        project("rattle_binary(name = \"tool\")")
        val settings = ConfigurationContext(open("a/b/src/main.rt", "fn |main() {}")).configuration!!
        val configuration = settings.configuration as SourceRunConfiguration
        configuration.command = "java -version"
        configuration.folder = System.getProperty("user.home")
        val output = CapturingProcessRunner(configuration.start()).runProcess(20_000)
        assertEquals(output.stderr, 0, output.exitCode)

        configuration.command = "surely-no-such-program x"
        try {
            configuration.start()
        } catch (expected: com.intellij.execution.ExecutionException) {
            assertTrue(expected.message, "surely-no-such-program" in expected.message!!)
            return
        }
        fail("It doesn't exist")
    }
}
