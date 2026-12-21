package com.jonnyzzz.rattle

import com.intellij.codeInsight.editorActions.SimpleTokenSetQuoteHandler
import com.intellij.lang.ASTNode
import com.intellij.lang.BracePair
import com.intellij.lang.Commenter
import com.intellij.lang.PairedBraceMatcher
import com.intellij.lang.folding.FoldingBuilderEx
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.SyntaxTraverser
import com.intellij.psi.tree.IElementType
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.antt.AnttElements
import com.jonnyzzz.rattle.antt.AnttTokens

class RattleCommenter : Commenter {
    override fun getLineCommentPrefix(): String = "//"
    override fun getBlockCommentPrefix(): String = "/*"
    override fun getBlockCommentSuffix(): String = "*/"
    override fun getCommentedBlockCommentPrefix(): String? = null
    override fun getCommentedBlockCommentSuffix(): String? = null
}

class AnttCommenter : Commenter {
    override fun getLineCommentPrefix(): String = "--"
    override fun getBlockCommentPrefix(): String = "{-"
    override fun getBlockCommentSuffix(): String = "-}"
    override fun getCommentedBlockCommentPrefix(): String? = null
    override fun getCommentedBlockCommentSuffix(): String? = null
}

/** Pairs the brackets of both languages, since a Rattle file has both. */
class BracketMatcher : PairedBraceMatcher {
    override fun getPairs(): Array<BracePair> = PAIRS
    override fun isPairedBracesAllowedBeforeType(leftBrace: IElementType, contextType: IElementType?): Boolean = true
    override fun getCodeConstructStart(file: PsiFile?, openingBraceOffset: Int): Int = openingBraceOffset

    private companion object {
        val PAIRS = arrayOf(
            BracePair(RattleTokens.LBRACE, RattleTokens.RBRACE, true),
            BracePair(RattleTokens.LPAREN, RattleTokens.RPAREN, false),
            BracePair(RattleTokens.LBRACKET, RattleTokens.RBRACKET, false),
            BracePair(AnttTokens.LBRACE, AnttTokens.RBRACE, false),
            BracePair(AnttTokens.LPAREN, AnttTokens.RPAREN, false),
            BracePair(AnttTokens.LBRACKET, AnttTokens.RBRACKET, false),
            BracePair(AnttTokens.LINSTANCE, AnttTokens.RINSTANCE, false),
            BracePair(AnttTokens.HOLE_OPEN, AnttTokens.HOLE_CLOSE, false),
        )
    }
}

/** Not for `'`, which starts a lifetime more often than a character. */
class QuoteHandler : SimpleTokenSetQuoteHandler(RattleTokens.STRING, AnttTokens.STRING)

/** Folds each bracket and each comment of several lines. */
class BracketFoldingBuilder : FoldingBuilderEx(), DumbAware {
    override fun buildFoldRegions(root: PsiElement, document: Document, quick: Boolean): Array<FoldingDescriptor> =
        SyntaxTraverser.psiTraverser(root)
            .filter { it.elementType in FOLDED }
            .filter {
                val range = it.textRange
                document.getLineNumber(range.startOffset) != document.getLineNumber(range.endOffset)
            }
            // The traverser's own `map` would make a region of each element, also of empty ones, which fails
            .toList()
            .map { FoldingDescriptor(it, foldedRange(it, document)) }
            .toTypedArray()

    /** A definition in AnTT keeps its first line. */
    private fun foldedRange(element: PsiElement, document: Document): TextRange {
        val range = element.textRange
        if (element.elementType !== AnttElements.SIGNATURE) return range
        return TextRange(document.getLineEndOffset(document.getLineNumber(range.startOffset)), range.endOffset)
    }

    override fun getPlaceholderText(node: ASTNode): String = when (node.elementType) {
        AnttElements.SIGNATURE -> " ..."
        RattleTokens.BLOCK_COMMENT, RattleTokens.DOC_COMMENT -> "/*...*/"
        AnttTokens.BLOCK_COMMENT -> "{-...-}"
        else -> "${node.firstChildNode?.text.orEmpty()}...${node.lastChildNode?.text?.takeIf { it.length <= 2 }.orEmpty()}"
    }

    override fun isCollapsedByDefault(node: ASTNode): Boolean = false

    private companion object {
        val FOLDED = setOf(
            RattleElements.BLOCK, AnttElements.BLOCK, AnttElements.SIGNATURE,
            RattleTokens.BLOCK_COMMENT, RattleTokens.DOC_COMMENT, AnttTokens.BLOCK_COMMENT,
        )
    }
}
