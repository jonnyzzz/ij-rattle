package com.jonnyzzz.rattle.antt

import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.TokenSet

class AnttTokenType(debugName: String) : IElementType(debugName, AnttLanguage) {
    override fun toString(): String = "AnTT:" + super.toString()
}

object AnttTokens {
    @JvmField val LINE_COMMENT = AnttTokenType("LINE_COMMENT")
    @JvmField val BLOCK_COMMENT = AnttTokenType("BLOCK_COMMENT")
    @JvmField val STRING = AnttTokenType("STRING")
    @JvmField val NUMBER = AnttTokenType("NUMBER")
    @JvmField val KEYWORD = AnttTokenType("KEYWORD")

    /** `→`, `×`, `:`, `=`, `↦`, `|`, `_` and `..`, which are reserved. */
    @JvmField val SIGN = AnttTokenType("SIGN")

    /** A name with no letter and no digit in it, such as `≡` or `◌++◌`. */
    @JvmField val OPERATOR = AnttTokenType("OPERATOR")

    /** A name that starts with a capital letter, which types do by convention. */
    @JvmField val TYPE_NAME = AnttTokenType("TYPE_NAME")
    @JvmField val NAME = AnttTokenType("NAME")

    /** A part that is still missing: `?` or `?name`. */
    @JvmField val HOLE = AnttTokenType("HOLE")
    @JvmField val HOLE_OPEN = AnttTokenType("{!")
    @JvmField val HOLE_CLOSE = AnttTokenType("!}")

    @JvmField val LBRACE = AnttTokenType("{")
    @JvmField val RBRACE = AnttTokenType("}")
    @JvmField val LPAREN = AnttTokenType("(")
    @JvmField val RPAREN = AnttTokenType(")")
    @JvmField val LBRACKET = AnttTokenType("[")
    @JvmField val RBRACKET = AnttTokenType("]")
    @JvmField val LINSTANCE = AnttTokenType("⦃")
    @JvmField val RINSTANCE = AnttTokenType("⦄")
    @JvmField val DOT = AnttTokenType(".")
    @JvmField val COMMA = AnttTokenType(",")
    @JvmField val SEMICOLON = AnttTokenType(";")
    @JvmField val AT = AnttTokenType("@")

    @JvmField val COMMENTS: TokenSet = TokenSet.create(LINE_COMMENT, BLOCK_COMMENT)
    @JvmField val STRINGS: TokenSet = TokenSet.create(STRING)
}
