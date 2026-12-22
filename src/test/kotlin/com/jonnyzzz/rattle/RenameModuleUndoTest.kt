package com.jonnyzzz.rattle

import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.refactoring.rename.RenameProcessor
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.PsiTestUtil
import com.jonnyzzz.rattle.psi.NamedElement

/** The IDE can only take back the renaming of files on a real disk. */
class RenameModuleUndoTest : HeavyPlatformTestCase() {
    fun testUndo() {
        val folder = tempDir.createVirtualDir()
        PsiTestUtil.addSourceRoot(module, folder)
        createChildData(folder, "BUILD.bazel")
        val src = createChildDirectory(folder, "src")
        val lib = createChildData(src, "lib.rt")
        setFileText(lib, "mod shapes;\nfn f() { shapes::make() }")
        val shapes = createChildData(src, "shapes.rt")
        setFileText(shapes, "pub fn make() {}")
        val submodules = createChildDirectory(src, "shapes")
        createChildData(submodules, "round.rt")
        val psi = psiManager.findFile(lib)!!
        fun state() = listOf(psi.text, shapes.name, submodules.name)
        val before = state()

        RenameProcessor(project, PsiTreeUtil.findChildOfType(psi, NamedElement::class.java)!!, "figures", false, false).run()
        assertEquals(listOf("mod figures;\nfn f() { figures::make() }", "figures.rt", "figures"), state())

        TestDialogManager.setTestDialog(TestDialog.OK, testRootDisposable)
        UndoManager.getInstance(project).undo(null)
        PsiDocumentManager.getInstance(project).commitAllDocuments()
        assertEquals(before, state())
    }
}
