package com.jonnyzzz.rattle

import com.intellij.codeInsight.generation.actions.CommentByLineCommentAction
import com.intellij.lang.folding.LanguageFolding
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.antt.AnttColorSettingsPage
import com.jonnyzzz.rattle.antt.AnttFileType

class EditorTest : BasePlatformTestCase() {
    private val program = """
        #![total]
        ghost { from std.List use map };

        #[inline]
        pub fn max(x: u8, y: u8) -> u8
            ensures { result ≡ specs.larger x y }
        {
            println!("{}", MAX);
            Vec::new(if x < y { y } else { x })
        }
    """.trimIndent()

    private fun errors(name: String, text: String): List<String> =
        PsiTreeUtil.findChildrenOfType(myFixture.configureByText(name, text), PsiErrorElement::class.java).map { it.errorDescription }

    fun testFileTypes() {
        assertEquals(RattleFileType, myFixture.configureByText("a.rt", "").fileType)
        assertEquals(AnttFileType, myFixture.configureByText("a.antt", "").fileType)
    }

    fun testParserFindsUnpairedBrackets() {
        assertEmpty(errors("a.rt", program))
        assertEquals(listOf("')' expected"), errors("a.rt", "fn f() { (a }"))
        assertEquals(listOf("'}' expected"), errors("a.rt", "fn f() { a"))
        assertEquals(listOf("Unexpected ')'"), errors("a.rt", "fn f() { ) }"))
        assertEmpty(errors("a.antt", "f = elim [ zero ↦ record { a = (1 , 2) } | suc n ↦ {! n !} ]"))
        assertEquals(listOf("')' expected"), errors("a.antt", "f = (a"))
    }

    fun testAnnotator() {
        myFixture.configureByText("a.rt", program)
        val colors = myFixture.doHighlighting().filter { it.forcedTextAttributesKey != null }
            .map { "${it.text} ${it.forcedTextAttributesKey.externalName}" }.distinct()
        assertEquals(
            listOf(
                "#![total] RATTLE_ATTRIBUTE", "#[inline] RATTLE_ATTRIBUTE", "max RATTLE_FUNCTION", "x RATTLE_PARAMETER",
                "u8 RATTLE_PRIMITIVE_TYPE", "y RATTLE_PARAMETER", "println RATTLE_MACRO", "MAX RATTLE_CONSTANT",
                "Vec RATTLE_TYPE", "new RATTLE_FUNCTION_CALL",
            ),
            colors,
        )
    }

    private fun shownTokens(): List<String> = buildList {
        val tokens = (myFixture.editor as EditorEx).highlighter.createIterator(0)
        while (!tokens.atEnd()) {
            add("${tokens.tokenType} ${tokens.start}")
            tokens.advance()
        }
    }

    private fun freshTokens(): List<String> = buildList {
        val lexer = SyntaxHighlighterFactory.getSyntaxHighlighter(myFixture.file.fileType, project, null)!!.highlightingLexer
        lexer.start(myFixture.editor.document.charsSequence)
        while (lexer.tokenType != null) {
            add("${lexer.tokenType} ${lexer.tokenStart}")
            lexer.advance()
        }
    }

    fun testHighlighterFollowsTyping() {
        for ((type, text) in listOf<Pair<FileType, String>>(
            RattleFileType to program,
            AnttFileType to AnttColorSettingsPage().demoText,
        )) {
            myFixture.configureByText(type, text)
            // Typing in a clause, a string and a comment changes how the text behind is read
            for (typed in listOf("{", "\"", "{-", "/*", "ensures ", "}")) {
                for (offset in 0..text.length step 7) {
                    myFixture.editor.caretModel.moveToOffset(offset)
                    WriteCommandAction.runWriteCommandAction(project) {
                        myFixture.editor.document.insertString(offset, typed)
                    }
                    assertEquals("$typed at $offset", freshTokens(), shownTokens())
                    WriteCommandAction.runWriteCommandAction(project) {
                        myFixture.editor.document.deleteString(offset, offset + typed.length)
                    }
                }
            }
        }
    }

    fun testComments() {
        for ((name, commented) in listOf("a.rt" to "//foo", "a.antt" to "--foo")) {
            myFixture.configureByText(name, "<caret>foo")
            CommentByLineCommentAction().actionPerformedImpl(project, myFixture.editor)
            assertEquals(commented, myFixture.editor.document.text.replace(" ", ""))
        }
    }

    fun testTypingPairs() {
        myFixture.configureByText("a.rt", "fn f<caret>")
        myFixture.type("(")
        myFixture.checkResult("fn f(<caret>)")
        myFixture.configureByText("a.rt", "f(<caret>)")
        myFixture.type("\"")
        myFixture.checkResult("f(\"<caret>\")")
        myFixture.configureByText("a.antt", "f = <caret>")
        myFixture.type("(")
        myFixture.checkResult("f = (<caret>)")
    }

    fun testFolding() {
        myFixture.configureByText("a.rt", "fn f()\n    ensures {\n        ⊤\n    }\n{\n    g(1)\n}\n/* a\n b */")
        val builder = LanguageFolding.INSTANCE.forLanguage(RattleLanguage)
        val regions = LanguageFolding.buildFoldingDescriptors(builder, myFixture.file, myFixture.editor.document, false)
            .map { it.placeholderText }
        assertEquals(listOf("{...}", "{...}", "/*...*/"), regions)
    }

    /** Unfinished code may end in an element with no text, which must not get a region. */
    fun testFoldingOfUnfinishedCode() {
        for (text in listOf("fn f() {\n    match x { a => ", "fn f(\n    a: &mu", "match x {\n    a =>", "fn f() {\n    let ")) {
            myFixture.configureByText("a.rt", text)
            val builder = LanguageFolding.INSTANCE.forLanguage(RattleLanguage)
            LanguageFolding.buildFoldingDescriptors(builder, myFixture.file, myFixture.editor.document, false)
                .forEach { assertFalse(text, it.range.isEmpty) }
        }
    }

    fun testColorPages() {
        for (page in listOf(RattleColorSettingsPage(), AnttColorSettingsPage())) {
            val text = page.demoText.replace(Regex("</?(attr|type|fn|macro)>"), "")
            assertEmpty(errors(if (page is AnttColorSettingsPage) "a.antt" else "a.rt", text))
        }
    }
}
