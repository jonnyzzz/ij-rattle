package com.jonnyzzz.rattle.features

import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.CommandProcessor
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.intellij.refactoring.IntroduceTargetChooser
import com.intellij.refactoring.RefactoringActionHandler
import com.intellij.refactoring.introduce.IntroduceTarget
import com.intellij.refactoring.rename.inplace.VariableInplaceRenamer
import com.intellij.refactoring.util.CommonRefactoringUtil
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleFile
import com.jonnyzzz.rattle.RattleTokens
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.ReferenceElement
import com.jonnyzzz.rattle.psi.back

private const val TITLE = "Introduce Variable"

/** Puts `let name = ..;` in front of the statement, and the name in place of the expression. */
class IntroduceVariable : RefactoringActionHandler {
    override fun invoke(project: Project, editor: Editor, file: PsiFile, dataContext: DataContext?) {
        if (file !is RattleFile || !CommonRefactoringUtil.checkReadOnlyStatus(project, file)) return
        PsiDocumentManager.getInstance(project).commitDocument(editor.document)
        val selection = editor.selectionModel
        val choices = if (selection.hasSelection()) listOfNotNull(selected(file, selection.selectionStart, selection.selectionEnd)) else Expressions.around(file, editor.caretModel.offset)
        when {
            choices.isEmpty() -> CommonRefactoringUtil.showErrorHint(project, editor, "No expression here that can be computed before its statement", TITLE, null)
            choices.size == 1 || ApplicationManager.getApplication().isUnitTestMode -> introduce(project, editor, file, choices.first())
            else -> IntroduceTargetChooser.showIntroduceTargetChooser(editor, choices.map(::Choice), { introduce(project, editor, file, it.expression) }, "Expressions", 0)
        }
    }

    override fun invoke(project: Project, elements: Array<out PsiElement>, dataContext: DataContext?) {}

    private fun selected(file: PsiFile, start: Int, end: Int): Expression? {
        val text = file.text.substring(start, end)
        if (text.isBlank()) return null
        return Expressions.at(file, TextRange(start + text.length - text.trimStart().length, end - text.length + text.trimEnd().length))
    }

    private class Choice(val expression: Expression) : IntroduceTarget {
        override fun getTextRange(): TextRange = expression.range
        override fun getPlace(): PsiElement = expression.parts.first()
        override fun render(): String = place.containingFile.text.substring(textRange.startOffset, textRange.endOffset).replace(Regex("\\s+"), " ").take(80)
        override fun isValid(): Boolean = expression.parts.all { it.isValid } && expression.statement.isValid
    }

    /** In one command, or taking it back needs more steps. */
    private fun introduce(project: Project, editor: Editor, file: PsiFile, expression: Expression) =
        CommandProcessor.getInstance().executeCommand(project, { change(project, editor, file, expression) }, TITLE, null)

    private fun change(project: Project, editor: Editor, file: PsiFile, expression: Expression) {
        val name = freeName(expression)
        val document = editor.document
        val range = expression.range
        val value = document.getText(range)
        val statement = expression.statement.textRange.startOffset
        val isWhole = range.startOffset == statement && generateSequence(expression.parts.last().nextSibling) { it.nextSibling }.firstOrNull { it.text.isNotBlank() }.elementType === RattleTokens.SEMICOLON
        WriteCommandAction.writeCommandAction(project, file).withName(TITLE).run<RuntimeException> {
            val declaration = "let $name = $value"
            if (isWhole) document.replaceString(range.startOffset, range.endOffset, declaration)
            else {
                document.replaceString(range.startOffset, range.endOffset, name)
                val line = document.getLineStartOffset(document.getLineNumber(statement))
                val indent = document.getText(TextRange(line, statement)).takeWhile { it == ' ' || it == '\t' }
                document.insertString(statement, "$declaration;\n$indent")
            }
            editor.selectionModel.removeSelection()
            editor.caretModel.moveToOffset(statement + "let ".length)
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }
        // Typing another name now changes both places
        val variable = PsiTreeUtil.getParentOfType(file.findElementAt(editor.caretModel.offset), NamedElement::class.java) ?: return
        VariableInplaceRenamer(variable, editor).performInplaceRename()
    }

    /** The name of the last field or function in it, or `value`, with a number if the function has that name already. */
    private fun freeName(expression: Expression): String {
        val function = PsiTreeUtil.findFirstParent(expression.statement) { it.elementType === RattleElements.FUNCTION } ?: expression.statement.containingFile
        val taken = PsiTreeUtil.findChildrenOfAnyType(function, NamedElement::class.java, ReferenceElement::class.java)
            .filter { back(it).elementType !== RattleTokens.DOT }.mapTo(HashSet()) { ((it as? NamedElement)?.name ?: it.text) }
        val isSimple = expression.parts.none { it.elementType === RattleTokens.OPERATOR && it.text !in setOf("::", "<", ">", ">>", "?") || it.text == "as" }
        // Not a type's name in `size_of::<u8>()`
        var angles = 0
        val last = expression.parts.filter { part ->
            if (part.text == "<") angles++
            (part is ReferenceElement && angles == 0).also { if (part.text == ">") angles-- else if (part.text == ">>") angles -= 2 }
        }.lastOrNull()?.text
        val base = last?.takeIf { isSimple && it.first().isLowerCase() && '#' !in it && RattleNamesValidator().isIdentifier(it, null) } ?: "value"
        return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base$it" }.first { it !in taken }
    }
}
