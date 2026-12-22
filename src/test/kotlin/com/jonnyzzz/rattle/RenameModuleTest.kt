package com.jonnyzzz.rattle

import com.intellij.openapi.application.runWriteAction
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.refactoring.BaseRefactoringProcessor.ConflictsInTestsException
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/** The first test follows one of rattle-intellij-plugin: see NOTICE.md. */
class RenameModuleTest : BasePlatformTestCase() {
    private val lib = "mod shapes;\nuse shapes::Square;\nuse crate::shapes::round::Circle;\nfn build() -> crate::shapes::Square { shapes::make() }"

    private fun project(main: String = lib) {
        myFixture.addFileToProject("BUILD.bazel", "rattle_library(name = \"c\")")
        myFixture.addFileToProject("src/shapes.rt", "pub mod round;\npub struct Square {}\npub fn make() -> Square { Square {} }")
        myFixture.addFileToProject("src/shapes/round.rt", "use super::Square;\npub struct Circle {}")
        myFixture.addFileToProject("src/lib.rt", main)
    }

    private fun file(path: String): PsiFile = PsiManager.getInstance(project).findFile(myFixture.findFileInTempDir(path)!!)!!

    /** All files, without the build file. */
    private fun files(): List<String> = buildList {
        val top = myFixture.findFileInTempDir(".")!!
        VfsUtilCore.iterateChildrenRecursively(top, null) { if (it.extension == "rt") add(VfsUtilCore.getRelativePath(it, top)!!); true }
    }.sorted()

    private fun renameAt(place: String, to: String) {
        myFixture.openFileInEditor(file("src/lib.rt").virtualFile)
        myFixture.editor.caretModel.moveToOffset(myFixture.file.text.indexOf(place.replace("|", "")) + place.indexOf('|'))
        myFixture.renameElementAtCaret(to)
    }

    private fun checkRenamed(name: String) {
        assertEquals(lib.replace("shapes", name), file("src/lib.rt").text)
        assertEquals(listOf("src/$name.rt", "src/$name/round.rt", "src/lib.rt").sorted(), files())
        assertEquals("use super::Square;\npub struct Circle {}", file("src/$name/round.rt").text)
    }

    fun testFromTheDeclaration() {
        project()
        renameAt("mod |shapes;", "figures")
        checkRenamed("figures")
    }

    fun testFromAUse() {
        project()
        renameAt("{ |shapes::make", "figures")
        checkRenamed("figures")
    }

    fun testFromTheFile() {
        project()
        myFixture.renameElement(file("src/shapes.rt"), "figures.rt")
        checkRenamed("figures")
    }

    fun testASubmodule() {
        project()
        myFixture.renameElement(file("src/shapes/round.rt"), "curved.rt")
        assertEquals(listOf("src/lib.rt", "src/shapes.rt", "src/shapes/curved.rt"), files())
        assertTrue(file("src/shapes.rt").text.startsWith("pub mod curved;"))
        assertEquals(lib.replace("round", "curved"), file("src/lib.rt").text)
    }

    /** `mod a { .. }` has no file, even if one has its name. */
    fun testAModuleInBraces() {
        project("mod shapes { pub fn f() {} }\nfn g() { shapes::f() }")
        renameAt("mod |shapes", "figures")
        assertEquals("mod figures { pub fn f() {} }\nfn g() { figures::f() }", file("src/lib.rt").text)
        assertEquals(listOf("src/lib.rt", "src/shapes.rt", "src/shapes/round.rt"), files())
    }

    private fun checkNotOverwritten(existing: String, rename: () -> Unit) {
        project()
        myFixture.addFileToProject(existing, "pub fn kept() {}")
        val before = files()
        try {
            rename()
        } catch (expected: ConflictsInTestsException) {
            assertTrue(expected.message, "already" in expected.message!!)
            assertEquals(before, files())
            assertEquals(lib, file("src/lib.rt").text)
            return
        }
        fail("$existing is in the way")
    }

    fun testAFileIsInTheWay() = checkNotOverwritten("src/figures.rt") { renameAt("mod |shapes;", "figures") }
    fun testAFolderIsInTheWay() = checkNotOverwritten("src/figures/a.rt") { renameAt("mod |shapes;", "figures") }
    fun testAFolderIsInTheWayOfTheFile() = checkNotOverwritten("src/figures/a.rt") { myFixture.renameElement(file("src/shapes.rt"), "figures.rt") }

    /** `mod a { mod b; }` has the file `a/b.rt`. */
    fun testAModuleInTheBracesOfAnother() {
        project("mod shapes { pub mod round; }\nfn f(c: shapes::round::Circle) {}")
        runWriteAction { file("src/shapes.rt").delete() }
        myFixture.renameElement(file("src/shapes/round.rt"), "curved.rt")
        assertEquals("mod shapes { pub mod curved; }\nfn f(c: shapes::curved::Circle) {}", file("src/lib.rt").text)
    }

    /** The root of a crate and a file with another ending are no modules. */
    fun testOtherNames() {
        project()
        myFixture.renameElement(file("src/lib.rt"), "main.rt")
        assertEquals(lib, file("src/main.rt").text)
        myFixture.renameElement(file("src/shapes.rt"), "shapes.txt")
        assertEquals(lib, file("src/main.rt").text)
    }
}
