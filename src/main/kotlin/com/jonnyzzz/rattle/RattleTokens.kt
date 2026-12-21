package com.jonnyzzz.rattle

import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.TokenSet

class RattleTokenType(debugName: String) : IElementType(debugName, RattleLanguage) {
    override fun toString(): String = "Rattle:" + super.toString()
}

object RattleTokens {
    @JvmField val LINE_COMMENT = RattleTokenType("LINE_COMMENT")
    @JvmField val BLOCK_COMMENT = RattleTokenType("BLOCK_COMMENT")
    @JvmField val DOC_COMMENT = RattleTokenType("DOC_COMMENT")

    @JvmField val KEYWORD = RattleTokenType("KEYWORD")

    /** `requires`, `ensures`, `ghost` and the words that start a clause only where one may stand. */
    @JvmField val CLAUSE_KEYWORD = RattleTokenType("CLAUSE_KEYWORD")
    @JvmField val IDENTIFIER = RattleTokenType("IDENTIFIER")
    @JvmField val LIFETIME = RattleTokenType("LIFETIME")
    @JvmField val STRING = RattleTokenType("STRING")
    @JvmField val CHAR = RattleTokenType("CHAR")
    @JvmField val NUMBER = RattleTokenType("NUMBER")
    @JvmField val OPERATOR = RattleTokenType("OPERATOR")

    @JvmField val BANG = RattleTokenType("!")
    @JvmField val POUND = RattleTokenType("#")
    @JvmField val LBRACE = RattleTokenType("{")
    @JvmField val RBRACE = RattleTokenType("}")
    @JvmField val LPAREN = RattleTokenType("(")
    @JvmField val RPAREN = RattleTokenType(")")
    @JvmField val LBRACKET = RattleTokenType("[")
    @JvmField val RBRACKET = RattleTokenType("]")
    @JvmField val COLON = RattleTokenType(":")
    @JvmField val COMMA = RattleTokenType(",")
    @JvmField val DOT = RattleTokenType(".")
    @JvmField val SEMICOLON = RattleTokenType(";")

    @JvmField val COMMENTS: TokenSet = TokenSet.create(LINE_COMMENT, BLOCK_COMMENT, DOC_COMMENT)
    @JvmField val STRINGS: TokenSet = TokenSet.create(STRING, CHAR)
}
