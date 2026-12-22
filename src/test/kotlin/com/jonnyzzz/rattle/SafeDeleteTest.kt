package com.jonnyzzz.rattle

import com.intellij.lang.refactoring.RefactoringSupportProvider
import com.intellij.lang.LanguageRefactoringSupport
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.psi.PsiElement
import com.intellij.refactoring.BaseRefactoringProcessor.ConflictsInTestsException
import com.intellij.refactoring.safeDelete.SafeDeleteProcessor
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/** `|` stands in front of the name of what is deleted. */
class SafeDeleteTest : BasePlatformTestCase() {
    private fun target(name: String, text: String): PsiElement {
        myFixture.configureByText(name, text.replace("|", "<caret>"))
        return myFixture.elementAtCaret
    }

    private fun delete(element: PsiElement) = SafeDeleteProcessor.createInstance(project, null, arrayOf(element), false, false).run()

    private fun check(name: String, before: String, after: String) {
        delete(target(name, before))
        myFixture.checkResult(after)
    }

    private fun checkUsed(name: String, text: String) {
        val element = target(name, text)
        try {
            delete(element)
        } catch (expected: ConflictsInTestsException) {
            myFixture.checkResult(text.replace("|", ""))
            return
        }
        fail("It is used, and was deleted: ${myFixture.file.text}")
    }

    private fun isOffered(name: String, text: String): Boolean {
        val element = target(name, text)
        val support: RefactoringSupportProvider? = LanguageRefactoringSupport.getInstance().forContext(element)
        return support?.isSafeDeleteAvailable(element) == true
    }

    fun testFunction() {
        check("a.rt", "fn a() {}\n\n/// Doc\n/// more\n#[total]\nfn |b() { b() }\n\nfn c() {}\n", "fn a() {}\n\nfn c() {}\n")
        check("a.rt", "fn a() {}\n\nfn |b() {}\n", "fn a() {}\n")
        checkUsed("a.rt", "fn |b() {}\nfn c() { b() }\n")
    }

    fun testUndo() {
        val text = "fn a() {}\n\n/// Doc\nfn b() {}\n\nfn c() {}\n"
        check("a.rt", text.replace("fn b", "fn |b"), "fn a() {}\n\nfn c() {}\n")
        myFixture.performEditorAction(IdeActions.ACTION_UNDO)
        myFixture.checkResult(text)
    }

    /** A comment that isn't the function's own stays. */
    fun testOtherComments() = check("a.rt", "// Section\n\nfn |b() {}\n\nfn c() {}\n", "// Section\n\nfn c() {}\n")

    fun testMembers() {
        check("a.rt", "struct P {\n    a: u8,\n    |b: u8,\n    c: u8,\n}\n", "struct P {\n    a: u8,\n    c: u8,\n}\n")
        check("a.rt", "struct P {\n    a: u8,\n    |b: u8,\n}\n", "struct P {\n    a: u8,\n}\n")
        check("a.rt", "enum E { A, |B, C }\n", "enum E { A, C }\n")
        check("a.rt", "impl P {\n    fn a() {}\n\n    fn |b() {}\n}\n", "impl P {\n    fn a() {}\n}\n")
    }

    fun testAntt() {
        check("a.antt", "a : A\na = x\n\n-- About f\npub |f : A → A\nf a = x\nf b = f y\n\ng : A\ng = x\n", "a : A\na = x\n\ng : A\ng = x\n")
        check("a.antt", "a : A\na = x\n\n|f : A\nf = x\n", "a : A\na = x\n")
        checkUsed("a.antt", "|f : A\nf = x\n\ng : A\ng = f\n")
    }

    fun testAnttMembers() {
        check("a.antt", "data D : Type where\n  a |b c : D\n", "data D : Type where\n  a c : D\n")
        check("a.antt", "data D : Type where\n  a : D\n  |b : D\n  c : D\n", "data D : Type where\n  a : D\n  c : D\n")
        check("a.antt", "data D : Type where\n  a : D\n  |b : D\n\nf : A\nf = x\n", "data D : Type where\n  a : D\n\nf : A\nf = x\n")
    }

    fun testWhatATraitMayNeed() = checkUsed("a.rt", "trait T { fn b(); }\nimpl T for P {\n    fn |b() {}\n}\n")

    /** What an import or a contract mentions is used. */
    fun testOtherFiles() {
        myFixture.addFileToProject("c/BUILD.bazel", "rattle_library(name = \"c\")")
        myFixture.addFileToProject("c/src/lib.rt", "fn f()\n    ensures { specs.limit ≡ a }\n{}")
        val spec = myFixture.addFileToProject("c/specs/Lib.antt", "pub limit : A\nlimit = b\n")
        myFixture.configureFromExistingVirtualFile(spec.virtualFile)
        myFixture.editor.caretModel.moveToOffset(5)
        try {
            delete(myFixture.elementAtCaret)
        } catch (expected: ConflictsInTestsException) {
            return
        }
        fail("The contract needs it")
    }

    fun testWhereItIsOffered() {
        assertTrue(isOffered("a.rt", "fn |b() {}"))
        assertTrue(isOffered("a.antt", "|b : A"))
        assertFalse(isOffered("a.rt", "fn b(|x: u8) {}"))
        // That would have to delete the file
        assertFalse(isOffered("a.rt", "mod |b;"))
        assertFalse(isOffered("a.antt", "mod |B"))
    }
}
