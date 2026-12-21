package com.jonnyzzz.rattle

import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.editor.EditorModificationUtil
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.IndexNotReadyException
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.codeStyle.CodeStyleManager
import com.intellij.psi.impl.DebugUtil
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.psi.AnttScope
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.ReferenceElement
import java.io.File
import kotlin.random.Random

/** Edits code as people do, and checks after each change that the IDE knows what it would know after reading the file again. */
class EditingTest : BasePlatformTestCase() {
    private fun example(path: String) = File("src/test/testData/rattle/rattle/examples/$path").readText()

    private val examples = listOf("chunks/src/lib.rt", "exprc/src/evaluate.rt", "chunks/specs/Lib.antt", "chunks/proofs/Halves.antt")

    /** The IDE parses only what changed, which has to give the tree of the whole text. */
    private fun checkTree(what: String) {
        PsiDocumentManager.getInstance(project).commitAllDocuments()
        val file = myFixture.file
        assertEquals(what, myFixture.editor.document.text, file.text)
        val fresh = PsiFileFactory.getInstance(project).createFileFromText("fresh.${file.virtualFile.extension}", file.language, file.text)
        assertEquals(what, DebugUtil.psiToString(fresh, true, false), DebugUtil.psiToString(file, true, false).replaceFirst(file.name, "fresh.${file.virtualFile.extension}"))
    }

    private fun undoManager() = UndoManager.getInstance(project)
    private fun fileEditor() = FileEditorManager.getInstance(project).selectedEditor as TextEditor

    /** Types each character, also those that the IDE has already put behind the caret. */
    private fun typeAll(name: String, code: String) {
        myFixture.configureByText(name, "")
        val start = System.nanoTime()
        for ((i, char) in code.withIndex()) {
            // The IDE indents by itself
            if (char == ' ' && code.substring(0, i).substringAfterLast('\n').isBlank()) continue
            val text = myFixture.editor.document.text
            val caret = myFixture.editor.caretModel.offset
            val next = (caret until text.length).firstOrNull { !text[it].isWhitespace() }
            // On the line above the `}` that the IDE has put there, one goes down to it
            if (char == '}' && next != null && text[next] == '}') myFixture.editor.caretModel.moveToOffset(next + 1) else myFixture.type(char)
            if (i % 7 == 0) {
                checkTree("typed ${i + 1} characters of $name")
                myFixture.doHighlighting()
            }
        }
        checkTree(name)
        val time = (System.nanoTime() - start) / 1_000_000 / code.length
        println("Checked typing of $name: $time ms for each character")
        assertTrue("$time ms for each character of $name", time < 200)
    }

    private fun words(text: String) = text.filterNot { it.isWhitespace() }

    fun testTypingRattle() {
        val code = "pub fn half(items: &[u8], at: usize) -> Option<u8>\n    ensures small { result ≡ None → at ≥ length items }\n{\n" +
            "    let one = items.get(at)?;\n    match one {\n        0 => None,\n        other => Some(other / 2), // \"half\"\n    }\n}\n"
        typeAll("a.rt", code)
        // Closers that the IDE adds are typed over, so there is none too many
        assertEquals(words(code), words(myFixture.editor.document.text))
        assertEmpty(myFixture.doHighlighting(com.intellij.lang.annotation.HighlightSeverity.ERROR))
    }

    fun testTypingAntt() {
        val code = "data Nat : Type 0 where\n  zero : Nat\n  suc : Nat → Nat\n\nplus : (a b : Nat) → Nat\nplus zero b = b\nplus (suc a) b = suc (plus a b)\n"
        myFixture.configureByText("a.antt", "")
        for (line in code.lines().dropLast(1)) {
            // Layout is up to the one who types, whatever indent the IDE proposes
            for (char in line) { myFixture.type(char); checkTree("typing '$line'") }
            myFixture.doHighlighting()
            WriteCommandAction.runWriteCommandAction(project) { EditorModificationUtil.insertStringAtCaret(myFixture.editor, "\n") }
        }
        checkTree("a.antt")
        assertEquals(code, myFixture.editor.document.text)
        assertEmpty(myFixture.doHighlighting(com.intellij.lang.annotation.HighlightSeverity.ERROR))
        assertEquals("Nat", (myFixture.file.findReferenceAt(code.lastIndexOf("Nat"))!!.resolve() as NamedElement).name)
    }

    /** Random edits, each checked, and then all of them undone and done again. */
    fun testRandomEdits() {
        val pieces = listOf("(", ")", "{", "}", "[", "\"", "'", "/*", "*/", "{-", "-}", "--", "//", "«", "λ x. ", "let x = a", "\n", "\n  ", " ", "ensures { ", "ghost ", ";", "=", ":", "a.b")
        for (path in examples) {
            val before = example(path)
            myFixture.configureByText("e." + path.substringAfterLast('.'), before)
            val document = myFixture.editor.document
            val random = Random(42)
            repeat(80) { round ->
                val at = random.nextInt(document.textLength)
                WriteCommandAction.runWriteCommandAction(project, "Edit $round", "group $round", {
                    when (random.nextInt(4)) {
                        0, 1 -> document.insertString(at, pieces.random(random))
                        2 -> document.deleteString(at, minOf(document.textLength, at + 1 + random.nextInt(40)))
                        // Moves a part of the code
                        else -> {
                            val end = minOf(document.textLength, at + 1 + random.nextInt(200))
                            val part = document.text.substring(at, end)
                            document.deleteString(at, end)
                            document.insertString(random.nextInt(document.textLength), part)
                        }
                    }
                })
                checkTree("$path, edit $round")
                if (round % 10 == 0) myFixture.doHighlighting()
            }
            val after = document.text
            var steps = 0
            while (undoManager().isUndoAvailable(fileEditor()) && document.text != before && steps++ < 200) { undoManager().undo(fileEditor()); checkTree("$path, undo $steps") }
            assertEquals(path, before, document.text)
            while (undoManager().isRedoAvailable(fileEditor()) && steps-- > 0) undoManager().redo(fileEditor())
            checkTree("$path, redone")
            assertEquals(path, after, document.text)
        }
    }

    private fun check(name: String, before: String, after: String, action: () -> Unit) {
        myFixture.configureByText(name, before)
        action()
        // Compared here, since a failure of `checkResult` doesn't tell the text
        val text = StringBuilder(myFixture.editor.document.text)
        myFixture.editor.caretModel.allCarets.map { it.offset }.sortedDescending().forEach { text.insert(it, "<caret>") }
        assertEquals(after, text.toString())
        checkTree(name)
    }

    fun testBackspace() {
        val backspace = { myFixture.performEditorAction(IdeActions.ACTION_EDITOR_BACKSPACE) }
        check("a.rt", "fn f(<caret>) {}", "fn f<caret> {}", backspace)
        check("a.rt", "fn f() { \"<caret>\" }", "fn f() { <caret> }", backspace)
        check("a.antt", "f = (<caret>)", "f = <caret>", backspace)
        check("a.antt", "f = {! <caret>!}", "f = {!<caret>!}", backspace)
    }

    fun testEnter() {
        check("a.rt", "fn f() {<caret>}", "fn f() {\n    <caret>\n}") { myFixture.type('\n') }
        check("a.rt", "fn f() {\n    a();<caret>\n}", "fn f() {\n    a();\n    <caret>\n}") { myFixture.type('\n') }
        check("a.antt", "record R : Type 0 where\n  one : A<caret>", "record R : Type 0 where\n  one : A\n  <caret>") { myFixture.type('\n') }
        check("a.rt", "fn f() {\n    g(<caret>)\n}", "fn f() {\n    g(\n        <caret>\n    )\n}") { myFixture.type('\n') }
        check("a.rt", "fn f() { // why {<caret>", "fn f() { // why {\n    <caret>") { myFixture.type('\n') }
        check("a.rt", "    a(\"//\", {<caret>", "    a(\"//\", {\n        <caret>\n    }") { myFixture.type('\n') }
        check("a.antt", "record R : Type 0 where<caret>", "record R : Type 0 where\n  <caret>") { myFixture.type('\n') }
        check("a.antt", "f =<caret>", "f =\n    <caret>") { myFixture.type('\n') }
        check("a.antt", "f : A → A\nf x = x<caret>\n", "f : A → A\nf x = x\n<caret>\n") { myFixture.type('\n') }
    }

    fun testSeveralCarets() {
        check("a.rt", "let a<caret> = 1;\nlet b<caret> = 2;", "let ax<caret> = 1;\nlet bx<caret> = 2;") { myFixture.type('x') }
    }

    fun testLinesAndSelections() {
        check("a.rt", "fn f() {\n    a<caret>();\n}", "fn f() {\n    a();\n    a<caret>();\n}") { myFixture.performEditorAction(IdeActions.ACTION_EDITOR_DUPLICATE) }
        check("a.rt", "fn f() {}\nfn <caret>g() {}\n", "fn <caret>g() {}\nfn f() {}\n") { myFixture.performEditorAction(IdeActions.ACTION_MOVE_LINE_UP_ACTION) }
        check("a.antt", "f : A\n<caret>f = a\n", "f : A\n<caret>") { myFixture.performEditorAction(IdeActions.ACTION_EDITOR_DELETE_LINE) }
        myFixture.configureByText("a.rt", "fn f() { g(a + b<caret>c) }")
        val selected = (1..5).map { myFixture.performEditorAction(IdeActions.ACTION_EDITOR_SELECT_WORD_AT_CARET); myFixture.editor.selectionModel.selectedText.orEmpty() }
        assertEquals("bc", selected[0])
        assertEquals(selected.sortedBy { it.length }, selected)
        assertContainsElements(selected, "(a + bc)")
    }

    fun testCutAndPaste() {
        val code = "fn f() {\n    first();\n    second();\n}\n"
        myFixture.configureByText("a.rt", code)
        myFixture.editor.selectionModel.setSelection(code.indexOf("    first"), code.indexOf("    second"))
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_CUT)
        checkTree("cut")
        myFixture.editor.caretModel.moveToOffset(myFixture.editor.document.text.indexOf('}'))
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_PASTE)
        checkTree("pasted")
        assertEquals("fn f() {\n    second();\n    first();\n}\n", myFixture.editor.document.text)
    }

    private fun target(place: String, text: String = myFixture.file.text): String? {
        PsiDocumentManager.getInstance(project).commitAllDocuments()
        return (myFixture.file.findReferenceAt(text.indexOf(place) + place.length - 1)?.resolve() as? NamedElement)?.let { "${it.containingFile.name}:${it.name}:${it.textOffset}" }
    }

    private fun replace(from: String, to: String) {
        val document = myFixture.editor.document
        val at = document.text.indexOf(from)
        WriteCommandAction.runWriteCommandAction(project) { document.replaceString(at, at + from.length, to) }
    }

    /** What a name means is cached, and has to change with the code. */
    fun testNamesFollowEdits() {
        myFixture.configureByText("a.rt", "fn f(one: u8) { let two = one; two }")
        assertEquals("a.rt:two:20", target("; two"))
        replace("let two", "let too")
        assertEquals(null, target("; two"))
        replace("one: u8", "two: u8")
        assertEquals("a.rt:two:5", target("; two"))

        myFixture.configureByText("a.antt", "one : A\ntwo : A\ntwo = one\n")
        assertEquals("a.antt:one:0", target("= one"))
        replace("one : A", "-- A comment\nuno : A")
        assertEquals(null, target("= one"))
        replace("uno : A", "one : A")
        assertEquals("a.antt:one:13", target("= one"))
    }

    fun testNamesFollowOtherFiles() {
        myFixture.addFileToProject("lib/antt-project.json", """{"name": "lib"}""")
        val other = myFixture.addFileToProject("lib/src/B.antt", "pub one : A\n")
        myFixture.configureByText("a.antt", "from lib.B use one\nf : A\nf = one\n")
        fun change(text: String) {
            val document = PsiDocumentManager.getInstance(project).getDocument(other)!!
            WriteCommandAction.runWriteCommandAction(project) { document.setText(text) }
        }
        assertEquals("B.antt:one:4", target("= one"))
        change("pub zero : A\npub one : A\n")
        assertEquals("B.antt:one:17", target("= one"))
        change("pub zero : A\n")
        assertFalse("B.antt" in target("= one").orEmpty())
        change("pub one : A\n")
        assertEquals("B.antt:one:4", target("= one"))
        WriteCommandAction.runWriteCommandAction(project) { other.delete() }
        assertFalse("B.antt" in target("= one").orEmpty())
        myFixture.addFileToProject("lib/src/B.antt", "\npub one : A\n")
        assertEquals("B.antt:one:5", target("= one"))
    }

    fun testRenameAndUndo() {
        val before = "fn f(<caret>one: u8) {\n    let two = one;\n    g(one, two)\n}\n"
        myFixture.configureByText("a.rt", before)
        myFixture.renameElementAtCaret("uno")
        myFixture.checkResult("fn f(uno: u8) {\n    let two = uno;\n    g(uno, two)\n}\n")
        checkTree("renamed")
        undoManager().undo(fileEditor())
        assertEquals(before.replace("<caret>", ""), myFixture.editor.document.text)
        checkTree("undone")
    }

    /** Completion after each character of a name, as the popup does. */
    fun testCompletionWhileTyping() {
        myFixture.configureByText("a.rt", "fn total(items: &[u8], start: usize) {\n    let started = start;\n    <caret>\n}\n")
        for (char in "sta") {
            myFixture.type(char)
            myFixture.completeBasic()
            assertContainsElements(myFixture.lookupElementStrings.orEmpty(), "start", "started")
        }
        myFixture.type("rted")
        myFixture.type(";")
        assertTrue(myFixture.editor.document.text, "\n    started;\n" in myFixture.editor.document.text)
        checkTree("completed")
    }

    /** Typing in the middle of a big file, with all that the editor does after each character. */
    fun testTypingInABigFile() {
        for (path in listOf("exprc/src/evaluate.rt", "chunks/proofs/Halves.antt")) {
            val text = example(path).let { part -> (part + "\n").repeat(300_000 / part.length) }
            myFixture.configureByText("big." + path.substringAfterLast('.'), text)
            myFixture.editor.caretModel.moveToOffset(text.indexOf('\n', text.length / 2) + 1)
            myFixture.doHighlighting()
            val times = "let half = (a.b".map { char ->
                val start = System.nanoTime()
                myFixture.type(char)
                PsiDocumentManager.getInstance(project).commitAllDocuments()
                (System.nanoTime() - start) / 1_000_000
            }.sorted()
            println("Checked typing in 300 KB of $path: ${times[times.size / 2]} ms, at most ${times.last()} ms")
            assertTrue("$path: $times", times[times.size / 2] < 500)
            checkTree(path)
        }
    }

    /** While the IDE indexes, a name may be refused in the way that the IDE expects, and it has to be found afterwards. */
    fun testEditingWhileIndexing() {
        for ((name, code) in listOf("a.rt" to "fn f(x: u8) {\n    <caret>g(x)\n}\n", "a.antt" to "f : A → A\nf x = <caret>x\n")) {
            myFixture.configureByText(name, code)
            DumbModeTestUtils.runInDumbModeSynchronously(project) {
                for (char in "ab(") { myFixture.type(char); checkTree(name) }
                // What the highlighting asks for; the fixture's own `doHighlighting` would wait for the indexes
                for (use in PsiTreeUtil.findChildrenOfType(myFixture.file, ReferenceElement::class.java)) {
                    try {
                        use.reference.resolve()
                        if (name == "a.antt") AnttScope.variable(use)
                    } catch (_: IndexNotReadyException) {
                    }
                }
                myFixture.breadcrumbsAtCaret
            }
            myFixture.doHighlighting()
            val text = myFixture.editor.document.text
            assertNotNull(name, myFixture.file.findReferenceAt(text.lastIndexOf('x'))!!.resolve())
        }
    }

    fun testCommentsOfSelections() {
        for ((name, comment) in listOf("a.rt" to "//", "a.antt" to "--")) {
            val code = "one = a\ntwo = b\n"
            myFixture.configureByText(name, code)
            myFixture.editor.selectionModel.setSelection(0, code.length - 1)
            myFixture.performEditorAction(IdeActions.ACTION_COMMENT_LINE)
            checkTree("commented")
            assertTrue(myFixture.editor.document.text.lines().filter { it.isNotEmpty() }.all { it.startsWith(comment) })
            myFixture.performEditorAction(IdeActions.ACTION_COMMENT_LINE)
            checkTree("uncommented")
            assertEquals(code, myFixture.editor.document.text)
            myFixture.performEditorAction(IdeActions.ACTION_COMMENT_BLOCK)
            checkTree("block commented")
            myFixture.performEditorAction(IdeActions.ACTION_COMMENT_BLOCK)
            assertEquals(words(code), words(myFixture.editor.document.text))
        }
    }

    /** A clause is AnTT, so what is typed around it changes the language of the text in it. */
    fun testTypingAroundAClause() {
        myFixture.configureByText("a.rt", "fn f(x: u8) -> u8\n    <caret>{ result ≡ x }\n{ x }\n")
        for (char in "ensures same ") { myFixture.type(char); checkTree("typed '$char'") }
        assertEquals("a.rt:x:5", target("≡ x"))
        repeat("ensures same ".length) { myFixture.performEditorAction(IdeActions.ACTION_EDITOR_BACKSPACE); checkTree("deleted $it") }
        myFixture.doHighlighting()
    }

    fun testRenameInSeveralFiles() {
        myFixture.addFileToProject("lib/antt-project.json", """{"name": "lib"}""")
        val other = myFixture.addFileToProject("lib/src/B.antt", "pub one : A\none = a\n")
        myFixture.configureByText("a.antt", "from lib.B use one\nf : A\nf = <caret>one\n")
        myFixture.renameElementAtCaret("uno")
        assertEquals("from lib.B use uno\nf : A\nf = uno\n", myFixture.editor.document.text)
        assertEquals("pub uno : A\nuno = a\n", other.text)
        assertEquals("B.antt:uno:4", target("= uno"))
    }

    /** Formatting has nothing to do, but must leave the code as it is. */
    fun testReformatKeepsCode() {
        for (path in examples) {
            val text = example(path)
            myFixture.configureByText("r." + path.substringAfterLast('.'), text)
            WriteCommandAction.runWriteCommandAction(project) { CodeStyleManager.getInstance(project).reformat(myFixture.file) }
            assertEquals(path, text, myFixture.editor.document.text)
            myFixture.performEditorAction(IdeActions.ACTION_SELECT_ALL)
            myFixture.performEditorAction(IdeActions.ACTION_EDITOR_AUTO_INDENT_LINES)
            assertEquals(path, words(text), words(myFixture.editor.document.text))
        }
    }

    /** Pasting keeps the lines' own indents, since they mean something in AnTT. */
    fun testPasteOfSeveralLines() {
        val part = "  two : A\n  three :\n      A\n"
        myFixture.configureByText("b.antt", part)
        myFixture.performEditorAction(IdeActions.ACTION_SELECT_ALL)
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_COPY)
        myFixture.configureByText("a.antt", "record R : Type 0 where\n  one : A\n<caret>")
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_PASTE)
        assertEquals("record R : Type 0 where\n  one : A\n$part", myFixture.editor.document.text)
        checkTree("pasted")
    }
}
