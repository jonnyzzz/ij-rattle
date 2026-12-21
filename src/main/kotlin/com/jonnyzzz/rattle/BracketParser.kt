package com.jonnyzzz.rattle

import com.intellij.lang.ASTNode
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.psi.tree.IElementType
import com.jonnyzzz.rattle.antt.AnttTokens

/** Makes a tree of a file's brackets, of either language, and of Rattle's attributes. */
class BracketParser(private val block: IElementType) : PsiParser {
    private class Open(val marker: PsiBuilder.Marker, val closer: IElementType, val attribute: PsiBuilder.Marker?)

    override fun parse(root: IElementType, builder: PsiBuilder): ASTNode {
        val file = builder.mark()
        val open = ArrayDeque<Open>()

        fun close(bracket: Open) {
            bracket.marker.done(block)
            bracket.attribute?.done(RattleElements.ATTRIBUTE)
        }

        while (!builder.eof()) {
            val type = builder.tokenType!!
            val attribute = if (startsAttribute(builder)) builder.mark() else null
            if (attribute != null) {
                builder.advanceLexer()
                if (builder.tokenType == RattleTokens.BANG) builder.advanceLexer()
            }

            val opener = builder.tokenType!!
            val closer = PAIRS[opener]
            if (closer != null) {
                val marker = builder.mark()
                builder.advanceLexer()
                open.addLast(Open(marker, closer, attribute))
            } else if (type in CLOSERS) {
                if (open.none { it.closer == type }) {
                    // A free-standing `]` may be a part of an operator's name in AnTT
                    val marker = builder.mark()
                    val text = builder.tokenText
                    builder.advanceLexer()
                    if (type == AnttTokens.RBRACKET) marker.drop() else marker.error("Unexpected '$text'")
                } else {
                    while (open.last().closer != type) {
                        reportUnclosed(builder, open.last())
                        close(open.removeLast())
                    }
                    builder.advanceLexer()
                    close(open.removeLast())
                }
            } else {
                builder.advanceLexer()
            }
        }
        while (open.isNotEmpty()) {
            reportUnclosed(builder, open.last())
            close(open.removeLast())
        }
        file.done(root)
        return builder.treeBuilt
    }

    private fun reportUnclosed(builder: PsiBuilder, bracket: Open) {
        if (bracket.closer != AnttTokens.RBRACKET) builder.error("'${CLOSER_TEXT[bracket.closer]}' expected")
    }

    private fun startsAttribute(builder: PsiBuilder): Boolean {
        if (builder.tokenType != RattleTokens.POUND) return false
        val next = builder.lookAhead(1)
        return next == RattleTokens.LBRACKET || next == RattleTokens.BANG && builder.lookAhead(2) == RattleTokens.LBRACKET
    }

    private companion object {
        val PAIRS: Map<IElementType, IElementType> = mapOf(
            RattleTokens.LBRACE to RattleTokens.RBRACE,
            RattleTokens.LPAREN to RattleTokens.RPAREN,
            RattleTokens.LBRACKET to RattleTokens.RBRACKET,
            AnttTokens.LBRACE to AnttTokens.RBRACE,
            AnttTokens.LPAREN to AnttTokens.RPAREN,
            AnttTokens.LBRACKET to AnttTokens.RBRACKET,
            AnttTokens.LINSTANCE to AnttTokens.RINSTANCE,
            AnttTokens.HOLE_OPEN to AnttTokens.HOLE_CLOSE,
        )
        val CLOSER_TEXT: Map<IElementType, String> = mapOf(
            RattleTokens.RBRACE to "}", RattleTokens.RPAREN to ")", RattleTokens.RBRACKET to "]",
            AnttTokens.RBRACE to "}", AnttTokens.RPAREN to ")", AnttTokens.RBRACKET to "]",
            AnttTokens.RINSTANCE to "⦄", AnttTokens.HOLE_CLOSE to "!}",
        )
        val CLOSERS: Set<IElementType> = CLOSER_TEXT.keys
    }
}
