package com.jonnyzzz.rattle

import com.intellij.ide.util.gotoByName.GotoSymbolModel2
import com.intellij.psi.impl.PsiManagerEx
import com.intellij.psi.search.LocalSearchScope
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.psi.NamedElement

class FeaturesTest : BasePlatformTestCase() {
    private fun rename(name: String, before: String, to: String, after: String) {
        myFixture.configureByText(name, before)
        myFixture.renameElementAtCaret(to)
        myFixture.checkResult(after)
    }

    fun testRename() {
        rename("a.rt", "fn <caret>f(x: u8) {}\nfn g() { f(1); }", "h", "fn h(x: u8) {}\nfn g() { h(1); }")
        rename("a.rt", "fn f(x<caret>: u8)\n    ensures { x ≡ 1 }\n{ x }\nfn g(x: u8) { x }", "y", "fn f(y: u8)\n    ensures { y ≡ 1 }\n{ y }\nfn g(x: u8) { x }")
        rename("a.antt", "map-<caret>id : A\nmap-id = b\n\nc : A\nc = map-id", "map-one", "map-one : A\nmap-one = b\n\nc : A\nc = map-one")
        rename("a.antt", "f : A → A\nf <caret>x = g x\nf' : A → A\nf' x = x", "y", "f : A → A\nf y = g y\nf' : A → A\nf' x = x")
    }

    fun testRenameWithFieldLabel() {
        rename("a.rt", "struct P { x: u8 } fn f(<caret>x: u8) { P { x: x } }", "y",
            "struct P { x: u8 } fn f(y: u8) { P { x: y } }")
    }

    fun testRenameAlias() {
        myFixture.addFileToProject("Ops.antt", "pub one : A")
        rename("a.antt", "from Ops use one as <caret>two\nf : A\nf = two", "three",
            "from Ops use one as three\nf : A\nf = three")
    }

    fun testOperatorEquation() {
        val file = myFixture.configureByText("a.antt", "◌⊕◌ : A → A → A\na ⊕ b = a")
        val name = PsiTreeUtil.findChildrenOfType(file, NamedElement::class.java).first()
        assertEquals(listOf("⊕"), ReferencesSearch.search(name).findAll().map { it.element.text })
    }

    fun testLocalOperatorSearch() {
        val file = myFixture.configureByText("a.antt", "◌⊕◌ : A → A → A\nf : A\nf = a ⊕ b\ng : A\ng = c ⊕ d")
        val name = PsiTreeUtil.findChildrenOfType(file, NamedElement::class.java).first()
        val scope = LocalSearchScope(file.children.last())
        assertEquals(listOf(file.text.lastIndexOf('⊕')), ReferencesSearch.search(name, scope).findAll().map { it.element.textOffset })
    }

    fun testRenameModuleAlias() {
        myFixture.addFileToProject("Ops.antt", "pub one : A")
        rename("a.antt", "use Ops as <caret>Other\nf : A\nf = Other.one", "Lib",
            "use Ops as Lib\nf : A\nf = Lib.one")
    }

    fun testGlobOperator() {
        val file = myFixture.addFileToProject("Ops.antt", "pub ◌⊕◌ : A → A → A")
        myFixture.addFileToProject("Use.antt", "from Ops use   *\nf : A\nf = a ⊕ b")
        val name = PsiTreeUtil.findChildrenOfType(file, NamedElement::class.java).single()
        assertEquals(listOf("⊕"), ReferencesSearch.search(name).findAll().map { it.element.text })
    }

    fun testLoopScope() {
        rename("a.rt", "fn f(<caret>x: A) { for x in x { g(x) } g(x) }", "y",
            "fn f(y: A) { for x in y { g(x) } g(y) }")
    }

    fun testConditionScope() {
        rename("a.rt", "fn f(<caret>x: A) { if let Some(x) = x { g(x) } else { g(x) } g(x) }", "y",
            "fn f(y: A) { if let Some(x) = y { g(x) } else { g(y) } g(y) }")
    }

    /** A `let` may stand behind another condition. */
    fun testConditionChains() {
        rename("a.rt", "fn f(<caret>x: A) { if a && let Some(x) = x && x > 1 { g(x) } else { g(x) } g(x) }", "y",
            "fn f(y: A) { if a && let Some(x) = y && x > 1 { g(x) } else { g(y) } g(y) }")
        rename("a.rt", "fn f(<caret>x: A) { while a && let Some(x) = x { g(x) } g(x) }", "y",
            "fn f(y: A) { while a && let Some(x) = y { g(x) } g(y) }")
    }

    /** What a guard binds is in scope in its own arm, and only there. */
    fun testGuardScope() {
        rename("a.rt", "fn f(<caret>x: A) { match a { B if let Some(x) = x => g(x), C(b) => g(x, b), _ => { g(x) } } }", "y",
            "fn f(y: A) { match a { B if let Some(x) = y => g(x), C(b) => g(y, b), _ => { g(y) } } }")
        rename("a.rt", "fn f() { match a { B(b) if b > 1 => { g(b) } C(<caret>b) => g(b), } }", "c",
            "fn f() { match a { B(b) if b > 1 => { g(b) } C(c) => g(c), } }")
    }

    fun testScopes() {
        fun target(name: String, text: String): Int? {
            myFixture.configureByText(name, text)
            return myFixture.file.findReferenceAt(myFixture.caretOffset)?.resolve()?.textOffset
        }
        assertEquals(13, target("a.rt", "fn f() { let x = 1; let x = <caret>x; }"))
        assertEquals(24, target("a.rt", "fn f() { let x = 1; let x = 2; <caret>x }"))
        assertEquals(null, target("a.rt", "fn f() { { let x = 1; } <caret>x }"))
        assertEquals(19, target("a.rt", "fn f() { a.map(|a, b| <caret>b) }"))
        assertEquals(35, target("a.rt", "fn f() { match a { None => 1, Some(x) => <caret>x } }"))
        // A constructor in a pattern is no variable
        assertEquals(26, target("a.antt", "data N : Type 0 where\n    zero : N\nf : N → N\nf zero = <caret>zero"))
        assertEquals(26, target("a.antt", "data N : Type 0 where\n    zero : N\nf : N → N\nf <caret>zero = zero"))
        // An equation starts with the name that it defines, which is no variable
        assertEquals(0, target("a.antt", "f : N → N\nf x = <caret>f x"))
        assertEquals(0, target("a.antt", "f : N → N\n<caret>f x = x"))
        assertEquals(0, target("a.antt", "◌+◌ : N\nf : N\nf = a <caret>+ b"))
    }

    /** A name such as `new` is in hundreds of files, and parsing them for each use of it takes minutes. */
    fun testOnlyTheTargetIsParsed() {
        for (i in 1..20) {
            myFixture.addFileToProject("c$i/BUILD.bazel", "rattle_library(name = \"c$i\")")
            myFixture.addFileToProject("c$i/src/lib.rt", "pub struct S$i {}\nimpl S$i { pub fn new() -> S$i { S$i {} } }")
            myFixture.addFileToProject("c$i/src/use.rt", "fn f() { S$i::new(); a.new() }")
        }
        val file = myFixture.findFileInTempDir("c7/src/use.rt")
        PsiManagerEx.getInstanceEx(project).setAssertOnFileLoadingFilter({ it.name.endsWith(".rt") && it.parent.parent.name != "c7" }, testRootDisposable)
        myFixture.openFileInEditor(file)
        for (use in listOf("::new", ".new")) {
            val target = myFixture.file.findReferenceAt(myFixture.file.text.indexOf(use) + use.length - 1)!!.resolve()!!
            assertEquals("/src/c7/src/lib.rt", target.containingFile.virtualFile.path)
        }
    }

    fun testRecordFields() {
        myFixture.addFileToProject("lib/antt-project.json", """{"name": "lib"}""")
        myFixture.addFileToProject("lib/src/A.antt", "pub record Pair : Type 0 where\n  pub old : N\n  pub new : N\n")
        myFixture.addFileToProject("lib/src/B.antt", "pub record Other : Type 0 where\n  pub old : N\n")
        for (text in listOf("f p = p.<caret>old", "f p = record { <caret>old = a; new = b }")) {
            myFixture.configureByText("a.antt", "from lib.A use Pair\nf : Pair → N\n$text\n")
            assertEquals("A.antt", myFixture.file.findReferenceAt(myFixture.caretOffset)!!.resolve()!!.containingFile.name)
        }
    }

    fun testDeclarationBehindALineWithOneName() {
        myFixture.configureByText("a.antt", "record R : Type 0 where\n  one :\n      f\n        after\n  two : A\n\ng : R → A\ng r = r.<caret>two\n")
        assertEquals("R", (myFixture.file.findReferenceAt(myFixture.caretOffset)!!.resolve() as NamedElement).container)
    }

    fun testOperatorUsages() {
        myFixture.addFileToProject("lib/antt-project.json", """{"name": "lib"}""")
        val operator = myFixture.addFileToProject("lib/src/Ops.antt", "infixl 6 ◌⊕◌\npub ◌⊕◌ : A → A → A\na ⊕ b = a\n")
        myFixture.addFileToProject("lib/src/Use.antt", "from lib.Ops use ◌⊕◌\nf : A\nf = b ⊕ c\n")
        val name = PsiTreeUtil.findChildrenOfType(operator, NamedElement::class.java).first { it.name == "◌⊕◌" }
        assertEquals(listOf("Ops.antt", "Use.antt", "Use.antt"), ReferencesSearch.search(name).findAll().map { it.element.containingFile.name }.sorted().takeLast(3))
    }

    fun testReexports() {
        myFixture.addFileToProject("lib/antt-project.json", """{"name": "lib"}""")
        myFixture.addFileToProject("lib/src/Lib.antt", "pub mod Deep\npub from lib.Deep use one as two\n")
        myFixture.addFileToProject("lib/src/Deep.antt", "pub one : A\n")
        myFixture.configureByText("a.antt", "from lib use two\nf : A\nf = <caret>two")
        assertEquals("Deep.antt", myFixture.file.findReferenceAt(myFixture.caretOffset)!!.resolve()!!.containingFile.name)
    }

    /** Each module passes on all of the next two layers' names, so there are millions of ways to the last one. */
    fun testReexportsByManyWays() {
        myFixture.addFileToProject("lib/antt-project.json", """{"name": "lib"}""")
        for (layer in 0..7) for (i in 0..5) {
            myFixture.addFileToProject("lib/src/M${layer}x$i.antt", (0..5).joinToString("") { "pub from lib.M${layer + 1}x$it use *\n" })
        }
        // Each passes on the other's names
        myFixture.addFileToProject("lib/src/M8x0.antt", "pub from lib.M8x1 use *\n")
        myFixture.addFileToProject("lib/src/M8x1.antt", "pub from lib.M8x0 use *\npub last : A\n")
        for ((name, file) in listOf("last" to "M8x1.antt", "missing" to null)) {
            myFixture.configureByText("a.antt", "from lib.M0x0 use $name\nf : A\nf = <caret>$name")
            val start = System.nanoTime()
            val target = myFixture.file.findReferenceAt(myFixture.caretOffset)!!.resolve()!!.containingFile.name
            val time = (System.nanoTime() - start) / 1_000_000
            assertEquals(file ?: "a.antt", target)
            assertTrue("'$name' takes $time ms", time < 5_000)
        }
    }

    private fun complete(name: String, text: String): List<String> {
        myFixture.configureByText(name, text)
        myFixture.completeBasic()
        return myFixture.lookupElementStrings.orEmpty()
    }

    fun testCompletion() {
        assertContainsElements(complete("a.rt", "fn first() {}\nfn f(farther: u8) { let fine = 1; f<caret> }"), "first", "farther", "fine", "for")
        assertContainsElements(complete("a.rt", "fn f() -> u8\n    e<caret>\n{}"), "ensures", "else")
        assertContainsElements(complete("a.rt", "#[<caret>]\nfn f() {}"), "total", "never_panics")
        assertContainsElements(complete("a.rt", "fn f(alpha: u8)\n    ensures { <caret> }\n{}"), "alpha", "result", "elim")
        assertContainsElements(complete("a.antt", "from l use ap, ◌++◌\nabc : A\nf : A\nf apple = <caret>"), "abc", "ap", "apple", "++", "elim")
    }

    fun testSymbols() {
        for ((typed, symbol) in listOf("\\lambda" to "λ", "\\==" to "≡", "\\mapsto" to "↦")) {
            myFixture.configureByText("a.antt", "f = $typed<caret>")
            myFixture.completeBasic()
            if (myFixture.lookup != null) myFixture.type('\n')
            myFixture.checkResult("f = $symbol<caret>")
        }
        myFixture.configureByText("a.rt", "fn f()\n    ensures { \\to<caret> }\n{}")
        myFixture.completeBasic()
        if (myFixture.lookup != null) myFixture.type('\n')
        assertTrue(myFixture.file.text, "{ → }" in myFixture.file.text)
    }

    fun testGoToSymbol() {
        myFixture.addFileToProject("b.rt", "struct Point { left: u8 }\nimpl Point { fn sum(&self) {} }")
        myFixture.addFileToProject("c.antt", "sum-is : A\n")
        val model = GotoSymbolModel2(project, testRootDisposable)
        for ((name, file) in listOf("Point" to "b.rt", "left" to "b.rt", "sum" to "b.rt", "sum-is" to "c.antt")) {
            assertEquals(name, listOf(file), model.getElementsByName(name, false, name).map { (it as NamedElement).containingFile.name })
        }
    }

    fun testBreadcrumbs() {
        myFixture.configureByText("a.rt", "impl Clone for Point { fn clone(&self) { a<caret> } }")
        assertEquals(listOf("impl Clone for Point", "clone"), myFixture.breadcrumbsAtCaret.map { it.text })
    }
}
