package com.jonnyzzz.rattle

import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.refactoring.BaseRefactoringProcessor.ConflictsInTestsException
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class RenameAnttModuleTest : BasePlatformTestCase() {
    private val lib = "pub mod Shapes\nmod Other\nfrom P.Shapes use area\nf : A\nf = area"
    private val main = "from P.Shapes use area\nuse P.Shapes as S\nfrom P.Shapes.Round use circle\nf : A\nf = area circle S.area"
    private val shapes = "pub mod Round\npub area : A\narea = a"

    private fun project(shapes: String = this.shapes) {
        myFixture.addFileToProject("antt-project.json", "{\"name\": \"P\"}")
        myFixture.addFileToProject("src/Lib.antt", lib)
        myFixture.addFileToProject("src/Main.antt", main)
        myFixture.addFileToProject("src/Shapes.antt", shapes)
        myFixture.addFileToProject("src/Shapes/Round.antt", "pub circle : A\ncircle = a")
    }

    private fun file(path: String): PsiFile = PsiManager.getInstance(project).findFile(myFixture.findFileInTempDir(path)!!)!!

    private fun files(): List<String> = buildList {
        val top = myFixture.findFileInTempDir("src")!!
        VfsUtilCore.iterateChildrenRecursively(top, null) { if (!it.isDirectory) add(VfsUtilCore.getRelativePath(it, top)!!); true }
    }.sorted()

    private fun renameAt(path: String, place: String, to: String) {
        myFixture.openFileInEditor(file(path).virtualFile)
        myFixture.editor.caretModel.moveToOffset(myFixture.file.text.indexOf(place.replace("|", "")) + place.indexOf('|'))
        myFixture.renameElementAtCaret(to)
    }

    private fun checkRenamed() {
        assertEquals(listOf("Figures.antt", "Figures/Round.antt", "Lib.antt", "Main.antt"), files())
        assertEquals(lib.replace("Shapes", "Figures"), file("src/Lib.antt").text)
        assertEquals(main.replace("Shapes", "Figures"), file("src/Main.antt").text)
    }

    fun testFromTheFile() {
        project()
        myFixture.renameElement(file("src/Shapes.antt"), "Figures.antt")
        checkRenamed()
    }

    fun testFromTheLineInTheParent() {
        project()
        renameAt("src/Lib.antt", "mod |Shapes", "Figures")
        checkRenamed()
    }

    fun testFromAnImport() {
        project()
        renameAt("src/Main.antt", "P.|Shapes use", "Figures.antt")
        checkRenamed()
    }

    /** `mod Shapes … where` with nothing below it names the file itself. */
    fun testTheFilesOwnLine() {
        project("pub mod Round\nmod Shapes {ℓ} where\npub area : A\narea = a")
        renameAt("src/Shapes.antt", "mod |Shapes", "Figures")
        checkRenamed()
        assertTrue(file("src/Figures.antt").text.contains("\nmod Figures {ℓ} where\n"))
    }

    fun testASubmodule() {
        project()
        myFixture.renameElement(file("src/Shapes/Round.antt"), "Curved.antt")
        assertEquals(shapes.replace("Round", "Curved"), file("src/Shapes.antt").text)
        assertEquals(main.replace("Round", "Curved"), file("src/Main.antt").text)
        assertEquals(listOf("Lib.antt", "Main.antt", "Shapes.antt", "Shapes/Curved.antt"), files())
    }

    /** A named block is a part of its file, even if a file has its name. */
    fun testABlock() {
        project("pub mod Round where\n  pub area : A\n  area = a")
        val before = files()
        renameAt("src/Shapes.antt", "mod |Round", "Curved")
        assertEquals(before, files())
        assertTrue(file("src/Shapes.antt").text.startsWith("pub mod Curved where"))
    }

    fun testNothingIsOverwritten() {
        project()
        myFixture.addFileToProject("src/Figures.antt", "kept : A")
        val before = files()
        try {
            renameAt("src/Lib.antt", "mod |Shapes", "Figures")
        } catch (expected: ConflictsInTestsException) {
            assertTrue(expected.message, "already" in expected.message!!)
            assertEquals(before, files())
            assertEquals(lib, file("src/Lib.antt").text)
            return
        }
        fail("src/Figures.antt is in the way")
    }

    /** A library's root has no name of its own. */
    fun testTheRoot() {
        project()
        myFixture.renameElement(file("src/Lib.antt"), "Root.antt")
        assertEquals(listOf("Main.antt", "Root.antt", "Shapes.antt", "Shapes/Round.antt"), files())
        assertEquals(main, file("src/Main.antt").text)
    }
}
