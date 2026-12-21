package com.jonnyzzz.rattle.features

import com.intellij.lang.documentation.AbstractDocumentationProvider
import com.intellij.lang.documentation.DocumentationMarkup
import com.intellij.openapi.editor.richcopy.HtmlSyntaxInfoUtil
import com.intellij.openapi.util.text.StringUtil
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleTokens
import com.jonnyzzz.rattle.antt.AnttElements
import com.jonnyzzz.rattle.psi.NamedElement

/** Shows a declaration with its contract or its type, and the comment above it. */
class SourceDocumentation : AbstractDocumentationProvider() {
    override fun getQuickNavigateInfo(element: PsiElement?, originalElement: PsiElement?): String? =
        (element as? NamedElement)?.let { StringUtil.escapeXmlEntities(signature(it)) }

    override fun generateDoc(element: PsiElement?, originalElement: PsiElement?): String? {
        if (element !is NamedElement) return null
        return buildString {
            append(DocumentationMarkup.DEFINITION_START)
            HtmlSyntaxInfoUtil.appendHighlightedByLexerAndEncodedAsHtmlCodeSnippet(this, element.project, element.declaration.language, signature(element), 1f)
            append(DocumentationMarkup.DEFINITION_END)
            val comment = comment(element)
            if (comment.isNotBlank()) {
                append(DocumentationMarkup.CONTENT_START)
                comment.split(Regex("\n\\s*\n")).forEach { append("<p>").append(StringUtil.escapeXmlEntities(it)).append("</p>") }
                append(DocumentationMarkup.CONTENT_END)
            }
            append(DocumentationMarkup.SECTIONS_START).append(DocumentationMarkup.SECTION_HEADER_START).append("Declared in")
            append(DocumentationMarkup.SECTION_SEPARATOR)
            append(StringUtil.escapeXmlEntities(listOfNotNull(element.containingFile.name, element.container).joinToString(", ")))
            append(DocumentationMarkup.SECTION_END).append(DocumentationMarkup.SECTIONS_END)
        }
    }

    companion object {
        /** The declaration without its body. */
        fun signature(element: NamedElement): String {
            val declaration = if (element.kind.isLocal) scope(element) else element.declaration
            var start = declaration.firstChild
            while (start is PsiComment || start is PsiWhiteSpace || start.elementType === RattleElements.ATTRIBUTE) start = start.nextSibling ?: break
            val end = when (declaration.elementType) {
                RattleElements.FUNCTION, RattleElements.TRAIT, RattleElements.MODULE ->
                    declaration.children.lastOrNull { it.elementType === RattleElements.BLOCK && it.firstChild.elementType === RattleTokens.LBRACE }
                AnttElements.SIGNATURE -> declaration.children.firstOrNull { it.elementType === AnttElements.CLAUSE }
                else -> null
            }
            val from = start?.textRange?.startOffset ?: declaration.textRange.startOffset
            val to = end?.textRange?.startOffset ?: declaration.textRange.endOffset
            val text = declaration.containingFile.text.substring(from, maxOf(from, to)).trimEnd()
            return StringUtil.shortenTextWithEllipsis(text, 2000, 0)
        }

        private fun scope(element: NamedElement): PsiElement =
            PsiTreeUtil.findFirstParent(element) { it.elementType === RattleElements.LET || it.elementType === AnttElements.LET } ?: element

        fun comment(element: NamedElement): String {
            val lines = ArrayDeque<String>()
            val inside = PsiTreeUtil.getChildrenOfTypeAsList(element.declaration, PsiComment::class.java).takeWhile { it.elementType === RattleTokens.DOC_COMMENT }
            inside.forEach { lines.add(strip(it.text)) }
            var before = element.declaration.prevSibling
            while (before is PsiComment || before is PsiWhiteSpace && before.text.count { it == '\n' } < 2) {
                if (before is PsiComment) {
                    // A comment at the end of a line is about that line
                    val previous = before.prevSibling
                    if (previous != null && !(previous is PsiWhiteSpace && '\n' in previous.text)) break
                    lines.addFirst(strip(before.text))
                }
                before = before.prevSibling
            }
            return lines.joinToString("\n").trim()
        }

        private fun strip(comment: String) = comment
            .removePrefix("///").removePrefix("//!").removePrefix("//").removePrefix("/**").removePrefix("/*").removeSuffix("*/")
            .removePrefix("--").removePrefix("{-").removeSuffix("-}").trim()
    }
}
