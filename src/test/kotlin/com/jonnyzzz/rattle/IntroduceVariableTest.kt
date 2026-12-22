package com.jonnyzzz.rattle

import com.intellij.codeInsight.template.impl.TemplateManagerImpl
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.refactoring.util.CommonRefactoringUtil.RefactoringErrorHintException
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.features.Expressions
import com.jonnyzzz.rattle.features.RattleRefactoringSupport

/** `[[..]]` is what is selected. */
class IntroduceVariableTest : BasePlatformTestCase() {
    private fun introduce(code: String) {
        myFixture.configureByText("a.rt", code.replace("[[", "<selection>").replace("]]", "<caret></selection>"))
        RattleRefactoringSupport().introduceVariableHandler.invoke(project, myFixture.editor, myFixture.file, DataContext.EMPTY_CONTEXT)
    }

    private fun check(before: String, after: String) {
        fun whole(body: String) = "fn f() {\n" + body.trimIndent().prependIndent("    ") + "\n}\n"
        introduce(whole(before))
        assertEquals(whole(after), myFixture.file.text)
    }

    private fun checkRefused(vararg bodies: String) {
        for (body in bodies) {
            val text = "fn f() {\n    $body\n}\n"
            try {
                introduce(text)
            } catch (expected: RefactoringErrorHintException) {
                assertEquals(text.replace("[[", "").replace("]]", ""), myFixture.file.text)
                continue
            }
            fail("$body became ${myFixture.file.text}")
        }
    }

    fun testCall() = check("let a = 1;\ng(1, [[a.size()]] + 2);", "let a = 1;\nlet size = a.size();\ng(1, size + 2);")
    fun testInALet() = check("let b = [[a * 2]] + 1;", "let value = a * 2;\nlet b = value + 1;")
    fun testAtTheEnd() = check("h();\n[[make_it(a)?]]", "h();\nlet make_it2 = make_it(a)?;\nmake_it2")
    fun testAWholeStatement() = check("h();\n[[g(1)]];\nk();", "h();\nlet g2 = g(1);\nk();")
    fun testNested() = check("if a {\n    for b in c {\n        g(P { q: [[b + 1]] });\n    }\n}", "if a {\n    for b in c {\n        let value = b + 1;\n        g(P { q: value });\n    }\n}")
    fun testCondition() = check("h();\nif [[a.b]] > 1 { k(); }", "h();\nlet b = a.b;\nif b > 1 { k(); }")
    fun testMatch() = check("let x = match [[a.next()]] { _ => 1 };", "let next = a.next();\nlet x = match next { _ => 1 };")
    fun testAfterABlock() = check("if a { b(); }\n[[c.d]].e();", "if a { b(); }\nlet d = c.d;\nd.e();")
    fun testTurbofishAndMacro() {
        check("g([[size_of::<u8>()]]);", "let size_of2 = size_of::<u8>();\ng(size_of2);")
        check("assert!([[a.b]] == 1);", "let b = a.b;\nassert!(b == 1);")
    }
    fun testCasts() = check("let y = [[a as u64]] + 1;", "let value = a as u64;\nlet y = value + 1;")

    fun testTakenNames() = check("let size = 1;\ng([[a.size()]]);", "let size = 1;\nlet size2 = a.size();\ng(size2);")
    /** The rename that follows would lose the `r#`. */
    fun testRawNames() = check("g([[a.r#type]]);", "let value = a.r#type;\ng(value);")

    /** Spaces at the ends of a selection don't matter. */
    fun testSpaces() = check("g(1,[[ a.b ]]);", "let b = a.b;\ng(1, b );")

    fun testNoWholeExpression() = checkRefused(
        "let x = [[a + b]] * c;", "let x = a * [[b + c]];", "let x = a - [[b - c]];", "let x = [[a +]] b;", "let x = -[[a + b]];",
        "let x = [[-a]].b;", "let x = a.[[b]];", "g[[(1)]];", "let x = [[a, b]];", "let [[x]] = a;", "let x: [[u8]] = a;", "g(P { [[q]]: 1 });", "[[let x = 1;]]",
        "let x = [[a::b]]::c;", "let x = a as [[u8]];",
    )

    /** What is written to or borrowed is no value. */
    fun testPlaces() = checkRefused("[[a.b]] = 1;", "[[a.b]] += 1;", "g(&[[a.b]]);", "g(&mut [[a.b]]);")

    /** In front of the statement, these would run at another time, more often, or without their variables. */
    fun testOtherTimes() = checkRefused(
        "while [[a.b()]] { k(); }", "let x = a && [[b.c()]];", "let x = a || g([[b.c()]]);", "g(|z| [[z + 1]]);", "g(|z| z + [[k(z)]]);", "g(|| [[k()]]);",
        "match a { Some(n) => [[n + 1]], _ => 1 }", "match a { n if [[n.b]] > 1 => 1, _ => 1 }", "if a { b(); } else if [[c.d()]] { e(); }",
    )

    /** Without a selection, the IDE offers these to choose from. */
    fun testChoices() {
        val text = "fn f() {\n    let x = g(a.b(1) + c);\n}\n"
        val file = myFixture.configureByText("a.rt", text)
        assertEquals(listOf("a", "a.b(1)", "a.b(1) + c", "g(a.b(1) + c)"), Expressions.around(file, text.indexOf("a.b")).map { it.range.substring(text) })
    }

    fun testTypingAnotherName() {
        TemplateManagerImpl.setTemplateTesting(testRootDisposable)
        introduce("fn f() {\n    g([[a.b(1)]] + 2);\n}\n")
        myFixture.type("other\n")
        assertEquals("fn f() {\n    let other = a.b(1);\n    g(other + 2);\n}\n", myFixture.file.text)
    }

    fun testUndo() {
        val text = "fn f() {\n    g(a.b(1) + 2);\n}\n"
        introduce(text.replace("a.b(1)", "[[a.b(1)]]"))
        myFixture.performEditorAction(IdeActions.ACTION_UNDO)
        assertEquals(text, myFixture.editor.document.text)
    }

    fun testUnknownMacro() = checkRefused("rules!([[a.b]]);")

    fun testOutsideOfCode() {
        for (code in listOf("const A: u8 = [[1 + 2]];", "fn f(a: [[u8]]) {}", "fn f()\n    requires { [[a]] }\n{}")) {
            try {
                introduce(code)
            } catch (expected: RefactoringErrorHintException) {
                continue
            }
            fail("$code became ${myFixture.file.text}")
        }
    }
}
