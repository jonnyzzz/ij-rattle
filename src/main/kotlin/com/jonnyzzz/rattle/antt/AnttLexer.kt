package com.jonnyzzz.rattle.antt

import com.intellij.lexer.LexerBase
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType

/**
 * Splits AnTT text into tokens, by section 2.1 of AnTT's `docs/surface-syntax.md`.
 *
 * A name is any run of characters other than white space and `( ) { } ⦃ ⦄ . ; , @ " « »`. So
 * `x+y`, `[]` and `map-++` are each one name, and `--` starts a comment only where a token starts.
 */
internal object AnttScanner {
    private val KEYWORDS = setOf(
        "data", "record", "where", "deriving", "module", "mutual", "use", "mod", "pub", "package",
        "unfoldable", "abbrev", "axiom", "unfold", "open", "unfolding", "ruleset", "let", "in", "do",
        "elim", "as", "infix", "infixl", "infixr", "Type", "𝕀", "𝔽", "coe", "fcoe", "tcoe", "hcom",
        "com", "λ",
    )
    private const val MAX_COLUMN = 1000
    private val SIGNS = setOf("→", "×", ":", "=", "↦", "|", "_")

    private val NUMBER = Regex(
        "0x[0-9a-fA-F]+(?:_[0-9a-fA-F]+)*+|0o[0-7]+(?:_[0-7]+)*+|0b[01]+(?:_[01]+)*+|[0-9]+(?:_[0-9]+)*+"
    )

    /** What may stand on a line before a word that is only a keyword at the start of a declaration. */
    private val DECLARATION_START = Regex(
        "(?:.*\\{)?\\s*(?:(?:pub|instance|pattern|unfoldable|abbrev|axiom)\\s+)*"
    )

    /** The type of the token at [start]. Its end is put into [end]. */
    fun scan(text: CharSequence, start: Int, limit: Int, end: IntArray): IElementType {
        fun token(type: IElementType, tokenEnd: Int): IElementType {
            end[0] = tokenEnd
            return type
        }

        val c = text[start]
        val next = if (start + 1 < limit) text[start + 1] else '\u0000'

        if (c.isWhitespace()) {
            var i = start + 1
            while (i < limit && text[i].isWhitespace()) i++
            return token(TokenType.WHITE_SPACE, i)
        }

        when (c) {
            '{' -> return when {
                next == '-' -> token(AnttTokens.BLOCK_COMMENT, blockCommentEnd(text, start, limit))
                // `M.{!}` names the operator `!`
                next == '!' && !(start + 2 < limit && text[start + 2] == '}') -> token(AnttTokens.HOLE_OPEN, start + 2)
                else -> token(AnttTokens.LBRACE, start + 1)
            }
            '}' -> return token(AnttTokens.RBRACE, start + 1)
            '(' -> return token(AnttTokens.LPAREN, start + 1)
            ')' -> return token(AnttTokens.RPAREN, start + 1)
            '⦃' -> return token(AnttTokens.LINSTANCE, start + 1)
            '⦄' -> return token(AnttTokens.RINSTANCE, start + 1)
            ',' -> return token(AnttTokens.COMMA, start + 1)
            ';' -> return token(AnttTokens.SEMICOLON, start + 1)
            '@' -> return token(AnttTokens.AT, start + 1)
            '.' -> return if (next == '.') token(AnttTokens.SIGN, start + 2) else token(AnttTokens.DOT, start + 1)
            '"' -> return token(AnttTokens.STRING, stringEnd(text, start, limit))
            '«' -> {
                var i = start + 1
                // No name is so long, and each of many quotes that aren't closed would read the line to its end
                val end = minOf(limit, start + MAX_COLUMN)
                while (i < end && text[i] != '»' && text[i] != '\n') i++
                return if (i < limit && text[i] == '»') token(AnttTokens.NAME, i + 1)
                else token(TokenType.BAD_CHARACTER, start + 1)
            }
            '»' -> return token(TokenType.BAD_CHARACTER, start + 1)
            '-' -> if (next == '-') {
                var i = start + 2
                while (i < limit && text[i] != '\n') i++
                return token(AnttTokens.LINE_COMMENT, i)
            }
            '!' -> if (next == '}' && !(start > 0 && text[start - 1] == '{')) return token(AnttTokens.HOLE_CLOSE, start + 2)
            'b' -> if (next == '\'') {
                val literalEnd = byteLiteralEnd(text, start, limit)
                if (literalEnd > 0) return token(AnttTokens.NUMBER, literalEnd)
            }
        }

        var i = start + 1
        while (i < limit && isNameChar(text[i])) i++
        return token(wordType(text, start, i, limit), i)
    }

    fun isNameChar(c: Char): Boolean = !c.isWhitespace() && c !in "(){}⦃⦄.;,@\"«»"

    private fun wordType(text: CharSequence, start: Int, end: Int, limit: Int): IElementType {
        val word = text.subSequence(start, end).toString()
        if (word == "[") return AnttTokens.LBRACKET
        if (word == "]") return AnttTokens.RBRACKET
        if (word[0] == '?') return AnttTokens.HOLE
        if (word[0] in '0'..'9' && NUMBER.matches(word)) return AnttTokens.NUMBER

        val isBehindDot = start > 0 && text[start - 1] == '.' && !(start > 1 && text[start - 2] == '.')
        val hasMember = end + 1 < limit && text[end] == '.' && isNameChar(text[end + 1])
        if (!isBehindDot && (!hasMember || word == "package")) {
            if (word in KEYWORDS || isDeclarationKeyword(word, text, start, end, limit)) return AnttTokens.KEYWORD
            if (word in SIGNS) return AnttTokens.SIGN
        }
        return when {
            word[0] in 'A'..'Z' || word[0] in "ℕℤℚℝ" -> AnttTokens.TYPE_NAME
            word.codePoints().noneMatch { Character.isLetterOrDigit(it) || it == '_'.code || it == '\''.code } ->
                AnttTokens.OPERATOR
            else -> AnttTokens.NAME
        }
    }

    /** Whether it is one of the words that are ordinary names anywhere but in front of a declaration. */
    private fun isDeclarationKeyword(word: String, text: CharSequence, start: Int, end: Int, limit: Int): Boolean {
        if (word != "from" && word != "instance" && word != "instances" && word != "pattern") return false

        var next = end
        while (next < limit && text[next] == ' ') next++
        if (next == end || next == limit || !isNameChar(text[next]) && text[next] != '«') return false
        var nextEnd = next
        while (nextEnd < limit && isNameChar(text[nextEnd])) nextEnd++
        val following = text.subSequence(next, nextEnd).toString()
        if (following == ":" || following == "=") return false
        if (word == "pattern" && following != "abbrev" && following != "unfoldable") return false

        var lineStart = start
        while (lineStart > 0 && text[lineStart - 1] != '\n') {
            // No declaration starts so far to the right, and each such word would read the line again
            if (start - lineStart > MAX_COLUMN) return false
            lineStart--
        }
        val before = text.subSequence(lineStart, start)
        return DECLARATION_START.matches(before) || word == "instance" && before.trimEnd().endsWith("let")
    }

    /** Block comments nest. One that is never closed takes the rest of the text. */
    private fun blockCommentEnd(text: CharSequence, start: Int, limit: Int): Int {
        var depth = 1
        var i = start + 2
        while (i + 1 < limit) {
            if (text[i] == '{' && text[i + 1] == '-') {
                depth++
                i += 2
            } else if (text[i] == '-' && text[i + 1] == '}') {
                depth--
                i += 2
                if (depth == 0) return i
            } else {
                i++
            }
        }
        return limit
    }

    /** A text ends on its line. */
    private fun stringEnd(text: CharSequence, start: Int, limit: Int): Int {
        var i = start + 1
        while (i < limit && text[i] != '\n') {
            when (text[i]) {
                '"' -> return i + 1
                '\\' -> i += if (i + 1 < limit && text[i + 1] != '\n') 2 else 1
                else -> i++
            }
        }
        return i
    }

    /** The end of a literal such as `b'a'`, `b'\n'` or `b'\x1f'`, or -1. */
    private fun byteLiteralEnd(text: CharSequence, start: Int, limit: Int): Int {
        fun at(i: Int) = if (i < limit) text[i] else '\u0000'
        val quote = when {
            at(start + 2) == '\\' && at(start + 3) == 'x' -> start + 6
            at(start + 2) == '\\' && at(start + 3) in "\\\"'nrt0" -> start + 4
            at(start + 2) in ' '..'~' && at(start + 2) != '\'' && at(start + 2) != '\\' -> start + 3
            else -> return -1
        }
        return if (at(quote) == '\'' && (quote + 1 >= limit || !isNameChar(text[quote + 1]))) quote + 1 else -1
    }
}

/** Has no state between tokens, so the editor can restart it at any of them. */
class AnttLexer : LexerBase() {
    private var buffer: CharSequence = ""
    private var limit = 0
    private var tokenStart = 0
    private val tokenEnd = IntArray(1)
    private var type: IElementType? = null

    override fun start(buffer: CharSequence, startOffset: Int, endOffset: Int, initialState: Int) {
        this.buffer = buffer
        limit = endOffset
        tokenEnd[0] = startOffset
        advance()
    }

    override fun advance() {
        tokenStart = tokenEnd[0]
        type = if (tokenStart >= limit) null else AnttScanner.scan(buffer, tokenStart, limit, tokenEnd)
    }

    override fun getState(): Int = 0
    override fun getTokenType(): IElementType? = type
    override fun getTokenStart(): Int = tokenStart
    override fun getTokenEnd(): Int = tokenEnd[0]
    override fun getBufferSequence(): CharSequence = buffer
    override fun getBufferEnd(): Int = limit
}
