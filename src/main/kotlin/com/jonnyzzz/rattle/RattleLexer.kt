package com.jonnyzzz.rattle

import com.intellij.lexer.LexerBase
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.jonnyzzz.rattle.antt.AnttScanner
import com.jonnyzzz.rattle.antt.AnttTokens

/**
 * Splits Rattle text into tokens, by the compiler's `compiler/syntax/specs/Tokens.antt`.
 *
 * The braces of a clause hold AnTT, as in `ensures { result ≡ x }`. The tokens between them are
 * those of [AnttTokens]. AnTT has comments, strings and names of its own, so they also decide which
 * brace closes the clause.
 */
class RattleLexer : LexerBase() {
    private enum class Mode {
        CODE,

        /** Behind the word that starts a clause, up to its `{`. */
        CLAUSE,

        /** Behind `for`, which starts a clause if a string follows: `for "x86_64-linux" { .. }`. */
        FOR,

        /** Behind the first braces of `ghost name: { .. } = { .. };`. */
        GHOST_TAIL,
        ANTT,
    }

    private var buffer: CharSequence = ""
    private var limit = 0
    private var tokenStart = 0
    private val tokenEnd = IntArray(1)
    private var type: IElementType? = null

    /** The state at the start of the token. */
    private var tokenState = 0

    private var mode = Mode.CODE
    private var isGhost = false

    /** Whether the last token was one that no clause follows, such as `if` or `=`. */
    private var isAfterOperator = false
    private var depth = 0

    override fun start(buffer: CharSequence, startOffset: Int, endOffset: Int, initialState: Int) {
        this.buffer = buffer
        limit = endOffset
        tokenEnd[0] = startOffset
        mode = Mode.entries[initialState and 7]
        isGhost = initialState and 8 != 0
        isAfterOperator = initialState and 16 != 0
        depth = initialState ushr 5
        advance()
    }

    override fun advance() {
        tokenStart = tokenEnd[0]
        tokenState = mode.ordinal or (if (isGhost) 8 else 0) or (if (isAfterOperator) 16 else 0) or (depth shl 5)
        type = when {
            tokenStart >= limit -> null
            mode == Mode.ANTT -> anttToken()
            else -> codeToken().also(::follow)
        }
    }

    override fun getState(): Int = tokenState
    override fun getTokenType(): IElementType? = type
    override fun getTokenStart(): Int = tokenStart
    override fun getTokenEnd(): Int = tokenEnd[0]
    override fun getBufferSequence(): CharSequence = buffer
    override fun getBufferEnd(): Int = limit

    private fun at(index: Int): Char = if (index < limit) buffer[index] else '\u0000'

    private fun anttToken(): IElementType {
        val type = AnttScanner.scan(buffer, tokenStart, limit, tokenEnd)
        if (type == AnttTokens.LBRACE || type == AnttTokens.HOLE_OPEN) depth++
        if (type == AnttTokens.RBRACE || type == AnttTokens.HOLE_CLOSE) {
            depth--
            if (depth == 0) {
                mode = if (isGhost) Mode.GHOST_TAIL else Mode.CODE
                isAfterOperator = false
                return RattleTokens.RBRACE
            }
        }
        return type
    }

    /** Moves to the mode behind a token of code. */
    private fun follow(type: IElementType) {
        if (type == TokenType.WHITE_SPACE || type in RattleTokens.COMMENTS) return

        val first = buffer[tokenStart]
        when {
            type == RattleTokens.CLAUSE_KEYWORD -> {
                mode = Mode.CLAUSE
                isGhost = isToken("ghost")
            }
            mode == Mode.CLAUSE && type == RattleTokens.LBRACE -> {
                mode = Mode.ANTT
                depth = 1
            }
            // `ensures* {`, `ensures name {`, `ghost name: {`, `prove! {`, and a macro's `$name`
            mode == Mode.CLAUSE && (type == RattleTokens.IDENTIFIER || type == RattleTokens.BANG
                || tokenEnd[0] == tokenStart + 1 && first in "*:=$") -> {}
            mode == Mode.GHOST_TAIL && isToken("=") -> mode = Mode.CLAUSE
            mode == Mode.FOR && type == RattleTokens.STRING -> mode = Mode.CLAUSE
            isToken("for") -> {
                mode = Mode.FOR
                isGhost = false
            }
            else -> {
                mode = Mode.CODE
                isGhost = false
            }
        }
        isAfterOperator = when (type) {
            RattleTokens.KEYWORD -> !(isToken("async") || isToken("move") || isToken("Self"))
            RattleTokens.OPERATOR -> !(first == '>' || isToken("|") || isToken("||"))
            // `!always`, but not the type of `fn exit() -> !`
            RattleTokens.BANG -> !at(tokenEnd[0]).isWhitespace()
            RattleTokens.DOT, RattleTokens.COLON, RattleTokens.LPAREN, RattleTokens.LBRACKET -> true
            else -> false
        }
    }

    private fun isToken(text: String): Boolean =
        tokenEnd[0] - tokenStart == text.length && buffer.startsWith(text, tokenStart)

    private fun token(type: IElementType, end: Int): IElementType {
        tokenEnd[0] = end
        return type
    }

    private fun codeToken(): IElementType {
        val start = tokenStart
        val c = buffer[start]
        return when {
            c.isWhitespace() -> {
                var i = start + 1
                while (i < limit && buffer[i].isWhitespace()) i++
                token(TokenType.WHITE_SPACE, i)
            }
            c == '/' && at(start + 1) == '/' -> lineComment()
            c == '/' && at(start + 1) == '*' -> blockComment()
            c in '0'..'9' -> token(RattleTokens.NUMBER, numberEnd())
            c == '"' || c == '\'' -> quoted(start)
            isWordChar(c) -> prefixedString() ?: word()
            else -> punctuation(c)
        }
    }

    private fun lineComment(): IElementType {
        var i = tokenStart + 2
        while (i < limit && buffer[i] != '\n') i++
        val third = at(tokenStart + 2)
        val isDoc = third == '!' || third == '/' && at(tokenStart + 3) != '/'
        return token(if (isDoc) RattleTokens.DOC_COMMENT else RattleTokens.LINE_COMMENT, i)
    }

    /** Block comments nest. One that is never closed takes the rest of the text. */
    private fun blockComment(): IElementType {
        val third = at(tokenStart + 2)
        val isDoc = third == '!' || third == '*' && at(tokenStart + 3) != '*' && at(tokenStart + 3) != '/'
        var open = 1
        var i = tokenStart + 2
        while (i < limit && open > 0) {
            if (buffer[i] == '/' && at(i + 1) == '*') {
                open++
                i += 2
            } else if (buffer[i] == '*' && at(i + 1) == '/') {
                open--
                i += 2
            } else {
                i++
            }
        }
        return token(if (isDoc) RattleTokens.DOC_COMMENT else RattleTokens.BLOCK_COMMENT, i)
    }

    private fun isWordChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    private fun wordEnd(start: Int): Int {
        var i = start
        while (i < limit && isWordChar(buffer[i])) i++
        return i
    }

    private fun decimalEnd(start: Int): Int {
        var i = start
        while (i < limit && (buffer[i] in '0'..'9' || buffer[i] == '_')) i++
        return i
    }

    private fun numberEnd(): Int {
        var end = decimalEnd(tokenStart)
        if (at(end) == '.') {
            if (at(end + 1) in '0'..'9') end = decimalEnd(end + 1)
            // The point of `1.`, but not that of `1..2` or `1.max(2)`
            else if (at(end + 1) != '.' && !isWordChar(at(end + 1))) return end + 1
        }
        val hasSignedExponent = (at(end) == 'e' || at(end) == 'E') && (at(end + 1) == '+' || at(end + 1) == '-')
        return wordEnd(if (hasSignedExponent) end + 2 else end)
    }

    /** A string, a character or a lifetime whose quote is at [quoteAt]. */
    private fun quoted(quoteAt: Int): IElementType {
        val quote = buffer[quoteAt]
        val first = at(quoteAt + 1)
        val firstLength = if (first.isHighSurrogate()) 2 else 1
        if (quote == '\'' && first != '\\' && at(quoteAt + 1 + firstLength) != '\'') {
            return if (isWordChar(first)) token(RattleTokens.LIFETIME, wordEnd(quoteAt + 1))
            else token(TokenType.BAD_CHARACTER, quoteAt + 1)
        }

        val type = if (quote == '"') RattleTokens.STRING else RattleTokens.CHAR
        var lineEnd = -1
        var i = quoteAt + 1
        while (i < limit) {
            val c = buffer[i]
            if (c == quote) return token(type, i + 1)
            if (c == '\n' && lineEnd < 0) lineEnd = i
            i += if (c == '\\') 2 else 1
        }
        // It is never closed, so most likely it is still being typed. Then the lines below are code.
        return token(type, if (lineEnd < 0) limit else lineEnd)
    }

    /** One such as `b".."`, `c".."`, `b'a'`, `r".."` or `br#".."#`, if there is one. */
    private fun prefixedString(): IElementType? {
        val start = tokenStart
        val c = buffer[start]
        if (c != 'b' && c != 'c' && c != 'r') return null

        val letters = if (c == 'r') 1 else 2
        if (at(start + letters - 1) == 'r') {
            var i = start + letters
            while (at(i) == '#') i++
            if (at(i) == '"') {
                val closer = "\"" + "#".repeat(i - start - letters)
                val close = buffer.indexOf(closer, i + 1)
                return token(RattleTokens.STRING, if (close < 0 || close + closer.length > limit) limit else close + closer.length)
            }
        }
        val next = at(start + 1)
        val isPrefix = c != 'r' && next == '"'
            // `b'a` is a name and a lifetime
            || c == 'b' && next == '\'' && !(isWordChar(at(start + 2)) && at(start + 3) != '\'')
        return if (isPrefix) quoted(start + 1) else null
    }

    private fun word(): IElementType {
        val start = tokenStart
        if (buffer[start] == 'r' && at(start + 1) == '#' && isWordChar(at(start + 2))) {
            return token(RattleTokens.IDENTIFIER, wordEnd(start + 2))
        }
        val end = wordEnd(start)
        val word = buffer.subSequence(start, end).toString()
        return token(
            when {
                word in CLAUSE_KEYWORDS -> RattleTokens.CLAUSE_KEYWORD
                word in KEYWORDS -> RattleTokens.KEYWORD
                word in CONTEXTUAL_CLAUSES && !isAfterOperator && isBeforeClause(end) -> RattleTokens.CLAUSE_KEYWORD
                word == "prove" && at(skipBlanks(end)) == '!' && at(skipBlanks(skipBlanks(end) + 1)) == '{' ->
                    RattleTokens.CLAUSE_KEYWORD
                else -> RattleTokens.IDENTIFIER
            },
            end,
        )
    }

    /** Whether a `{` follows, or a clause's name and a `{`. */
    private fun isBeforeClause(end: Int): Boolean {
        val next = skipBlanks(end)
        return at(next) == '{' || at(skipBlanks(wordEnd(next))) == '{'
    }

    private fun skipBlanks(start: Int): Int {
        var i = start
        while (i < limit && buffer[i].isWhitespace()) i++
        return i
    }

    private fun punctuation(c: Char): IElementType {
        val start = tokenStart
        val operator = OPERATORS.firstOrNull { buffer.startsWith(it, start) && start + it.length <= limit }
        if (operator != null) return token(RattleTokens.OPERATOR, start + operator.length)
        return token(
            when (c) {
                '{' -> RattleTokens.LBRACE
                '}' -> RattleTokens.RBRACE
                '(' -> RattleTokens.LPAREN
                ')' -> RattleTokens.RPAREN
                '[' -> RattleTokens.LBRACKET
                ']' -> RattleTokens.RBRACKET
                ':' -> RattleTokens.COLON
                ',' -> RattleTokens.COMMA
                '.' -> RattleTokens.DOT
                ';' -> RattleTokens.SEMICOLON
                '!' -> RattleTokens.BANG
                '#' -> RattleTokens.POUND
                // The `$` is that of `macro_rules!`
                '+', '-', '*', '/', '%', '&', '|', '^', '<', '>', '=', '?', '@', '$' -> RattleTokens.OPERATOR
                else -> TokenType.BAD_CHARACTER
            },
            start + if (c.isHighSurrogate() && at(start + 1).isLowSurrogate()) 2 else 1,
        )
    }

    private companion object {
        val CLAUSE_KEYWORDS = setOf("requires", "ensures", "ghost")
        val CONTEXTUAL_CLAUSES = setOf("always", "canceled", "panics_only_if", "spec", "total_if")

        val KEYWORDS = setOf(
            "_", "Self", "abstract", "as", "async", "await", "become", "box", "break", "const", "continue",
            "crate", "do", "dyn", "else", "enum", "extern", "false", "final", "fn", "for", "gen", "if", "impl",
            "in", "let", "loop", "macro", "match", "mod", "move", "mut", "override", "priv", "pub", "ref",
            "return", "self", "static", "struct", "super", "trait", "true", "try", "type", "typeof", "unsafe",
            "unsized", "use", "virtual", "where", "while", "yield",
        )

        /** Those of several characters. The longest come first. */
        val OPERATORS = listOf(
            "<<=", ">>=", "..=", "<<", ">>", "<=", ">=", "==", "!=", "&&", "||", "::", "->", "=>", "..",
            "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=",
        )
    }
}
