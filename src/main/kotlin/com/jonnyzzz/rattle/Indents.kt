package com.jonnyzzz.rattle

import com.intellij.lang.Language
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.codeStyle.lineIndent.LineIndentProvider
import com.jonnyzzz.rattle.antt.AnttLanguage

/** The indent of a new line, from the line above. It reads only text, since code is mostly broken while it is typed. */
class SourceIndents : LineIndentProvider {
    override fun isSuitableFor(language: Language?): Boolean = language === RattleLanguage || language === AnttLanguage

    override fun getLineIndent(project: Project, editor: Editor, language: Language?, offset: Int): String? {
        val text = editor.document.immutableCharSequence
        var end = minOf(offset, text.length)
        while (end > 0 && text[end - 1].isWhitespace()) end--
        if (end == 0) return ""

        val start = text.lastIndexOf('\n', end - 1) + 1
        val line = text.subSequence(start, end)
        val indent = line.takeWhile { it == ' ' || it == '\t' }.toString()
        val next = text.subSequence(minOf(offset, text.length), text.length).firstOrNull { it != ' ' && it != '\t' }
        val code = withoutComment(line, if (language === AnttLanguage) "--" else "//")
        return when {
            code.lastOrNull() in OPENERS -> if (next in CLOSERS) indent else indent + INDENT
            language !== AnttLanguage -> indent
            code == "where" || code.endsWith(" where") -> "$indent  "
            code.endsWith(" =") || code.endsWith(" :") -> indent + INDENT
            else -> indent
        }
    }

    private fun withoutComment(line: CharSequence, comment: String): String {
        val at = line.indexOf(comment)
        // Not in a string, such as that of a URL
        val isComment = at >= 0 && line.subSequence(0, at).count { it == '"' } % 2 == 0
        return (if (isComment) line.subSequence(0, at) else line).trim().toString()
    }

    private companion object {
        const val INDENT = "    "
        const val OPENERS = "{(["
        const val CLOSERS = "})]"
        operator fun String.contains(char: Char?) = char != null && indexOf(char) >= 0
    }
}
