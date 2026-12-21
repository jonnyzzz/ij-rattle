package com.jonnyzzz.rattle.antt

import com.intellij.lang.ASTNode
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.psi.tree.IElementType
import com.jonnyzzz.rattle.antt.AnttElements as E
import com.jonnyzzz.rattle.antt.AnttTokens as T

class AnttParser : PsiParser {
    override fun parse(root: IElementType, builder: PsiBuilder): ASTNode {
        val file = builder.mark()
        val parsing = AnttParsing(builder)
        while (!builder.eof()) parsing.declarations()
        file.done(root)
        return builder.treeBuilt
    }
}

/**
 * Finds declarations by AnTT's layout rule, and the names that they and their terms bind.
 *
 * It leaves terms as runs of names and brackets, since how operators group depends on imports.
 */
class AnttParsing(private val b: PsiBuilder) {
    private val closers = ArrayDeque<IElementType>()
    private var depth = 0

    private fun at(type: IElementType) = b.tokenType === type
    private fun at(type: IElementType, text: String) = b.tokenType === type && b.tokenText == text
    private fun atSign(text: String) = at(T.SIGN, text)
    private fun atKeyword(text: String) = at(T.KEYWORD, text)
    private fun atName() = b.tokenType in NAMES
    private fun atClose() = b.eof() || b.tokenType in closers

    /** The column of a token that is the first on its line, or else -1. */
    private fun lineColumn(): Int {
        val text = b.originalText
        var start = b.currentOffset
        while (start > 0 && text[start - 1] == ' ') start--
        return if (start == 0 || text[start - 1] == '\n') b.currentOffset - start else -1
    }

    /** All to the end of the file, or of what [stops] ends. */
    fun declarations() {
        while (!b.eof()) if (startsDeclaration()) declaration(lineColumn()) else element()
    }

    /** A clause's text in a Rattle file: a term, or the imports of a `ghost` block. */
    fun contents(stops: () -> Boolean) {
        if (atImport()) import()
        while (!stops() && !b.eof()) element()
    }

    private fun atImport(): Boolean {
        if (!at(T.KEYWORD)) return false
        val ahead = Ahead()
        ahead.skipMarks()
        return ahead.type === T.KEYWORD && (ahead.text == "from" || ahead.text == "use")
    }

    private fun textAhead(count: Int): String {
        val ahead = Ahead()
        repeat(count) { ahead.next() }
        return ahead.text
    }

    /** Walks over the tokens to come. The builder's own `lookAhead(n)` counts from the current token each time. */
    private inner class Ahead {
        private var raw = 0
        val type: IElementType? get() = b.rawLookup(raw)
        val text: String get() = if (type == null) "" else b.originalText.substring(b.rawTokenTypeStart(raw), b.rawTokenTypeStart(raw + 1))

        /** Whether the last [next] went on to another line. */
        var isOnNewLine = false
            private set

        fun next() {
            isOnNewLine = false
            if (type != null) raw++
            while (true) {
                val type = type ?: return
                if (type !== com.intellij.psi.TokenType.WHITE_SPACE && type !in T.COMMENTS) return
                if ('\n' in text) isOnNewLine = true
                raw++
            }
        }

        /** No declaration has many, and each of a thousand lines with a `pub` alone would read all the others. */
        fun skipMarks() {
            var count = 0
            while (type === T.KEYWORD && text in MARKS && count++ < MAX_MARKS) next()
        }
    }

    /** Whether a declaration starts at this token, which has to be the first on its line. */
    private fun startsDeclaration(): Boolean {
        if (b.tokenType !== T.KEYWORD && !atDeclaredName(b.tokenType) || lineColumn() < 0) return false
        val ahead = Ahead()
        ahead.skipMarks()
        if (ahead.type === T.KEYWORD) return ahead.text in DECLARATIONS

        // `name other {level} :`
        var names = 0
        while (atDeclaredName(ahead.type)) {
            // A term may end with a line that has a name alone, and the next line starts a declaration of its own
            if (names++ > 0 && ahead.isOnNewLine || names > MAX_AHEAD) return false
            ahead.next()
        }
        if (names == 0) return false
        if (ahead.type === T.LBRACE) {
            var open = 0
            var count = 0
            do {
                val type = ahead.type ?: return false
                if (type === T.LBRACE) open++
                if (type === T.RBRACE) open--
                if (count++ > MAX_AHEAD) return false
                ahead.next()
            } while (open > 0)
        }
        return ahead.type === T.SIGN && ahead.text == ":"
    }

    private fun atDeclaredName(type: IElementType?) = type in NAMES || type === T.NUMBER

    private fun declaration(column: Int) {
        if (atImport()) return import()
        nested { declarationHere(column) }
    }

    /** Reads what may hold others of its kind, or just a token where they are nested deeper than the stack allows. */
    private inline fun nested(read: () -> Unit) {
        if (depth > MAX_DEPTH) return b.advanceLexer()
        depth++
        read()
        depth--
    }

    private fun declarationHere(column: Int) {
        val marker = b.mark()
        while (b.tokenType === T.KEYWORD && b.tokenText in MARKS) b.advanceLexer()
        var type: IElementType = E.SIGNATURE
        if (at(T.KEYWORD)) {
            type = KINDS[b.tokenText] ?: E.FIXITY
            b.advanceLexer()
            // `mod _` has no name
            if (type !== E.FIXITY && atName()) name(E.DECLARED_NAME) else if (atSign("_")) b.advanceLexer()
        } else {
            while (atDeclaredName(b.tokenType)) name(E.DECLARED_NAME)
        }
        if (type === E.FIXITY) {
            val line = b.currentOffset
            while (!b.eof() && (lineColumn() < 0 || b.currentOffset == line)) element()
            return marker.done(type)
        }
        if (at(T.LBRACE)) brackets(isBinderList = true)

        // It goes on to the next line that starts left of it, or starts another at its column
        while (!b.eof()) {
            val start = lineColumn()
            if (start in 0..column && (start < column || startsDeclaration())) break
            when {
                start > column && startsDeclaration() -> declaration(start)
                start == column && !at(T.KEYWORD) -> clause(column)
                else -> element()
            }
        }
        marker.done(type)
    }

    /** One of a definition's equations, such as `suc m + n = suc (m + n)`. */
    private fun clause(column: Int) {
        val marker = b.mark()
        val pattern = b.mark()
        var isFirst = true
        while (!b.eof() && !atSign("=") && (isFirst || lineColumn() !in 0..column)) {
            patternElement()
            isFirst = false
        }
        pattern.done(E.PATTERN)
        // A line may start with the `=`, where the name in front of it is still to be typed
        if (isFirst && !b.eof()) b.advanceLexer()
        while (!b.eof() && lineColumn() !in 0..column) {
            if (startsDeclaration()) declaration(lineColumn()) else element()
        }
        marker.done(E.CLAUSE)
    }

    /** `from a.b use c, d as e` or `use a.b as c` */
    private fun import() {
        val marker = b.mark()
        val start = b.currentOffset
        while (b.tokenType === T.KEYWORD && b.tokenText in MARKS) b.advanceLexer()
        val column = lineColumn().coerceAtLeast(0)
        b.advanceLexer()
        while (!b.eof() && !atClose() && (b.currentOffset == start || lineColumn() !in 0..column)) {
            when {
                atKeyword("as") -> {
                    b.advanceLexer()
                    if (atName()) name(E.ALIAS)
                }
                b.tokenType?.language !== AnttLanguage -> break
                // Fields of an `open` line and names that are given in braces
                b.tokenType in PAIRS -> brackets(false)
                atName() -> name(E.REFERENCE)
                else -> b.advanceLexer()
            }
        }
        marker.done(E.IMPORT)
    }

    private fun name(type: IElementType) {
        val marker = b.mark()
        b.advanceLexer()
        marker.done(type)
    }

    /** A token, or a bracket with all that it holds. */
    fun element() {
        when {
            b.tokenType in PAIRS -> brackets(false)
            at(T.RBRACKET) -> b.advanceLexer()
            b.tokenType in CLOSERS -> {
                val marker = b.mark()
                val text = b.tokenText
                b.advanceLexer()
                marker.error("Unexpected '$text'")
            }
            atName() -> name(E.REFERENCE)
            at(T.KEYWORD, "λ") -> nested {
                val marker = b.mark()
                b.advanceLexer()
                while (!atClose() && !at(T.DOT) && lineColumn() != 0) patternElement()
                marker.done(E.PATTERN)
            }
            atKeyword("let") -> nested { let() }
            else -> b.advanceLexer()
        }
    }

    /** The `let x : A = a in` of a term. */
    private fun let() {
        val marker = b.mark()
        b.advanceLexer()
        val pattern = b.mark()
        if (atKeyword("instance")) b.advanceLexer()
        while (!atClose() && !atSign(":") && !atSign("=") && !atKeyword("in") && lineColumn() != 0) patternElement()
        pattern.done(E.PATTERN)
        while (!atClose() && !atKeyword("in") && b.tokenType !in SEPARATORS && lineColumn() != 0) element()
        marker.done(E.LET)
    }

    private fun patternElement() {
        when {
            b.tokenType in PAIRS -> bracketed { patternGroup { atClose() } }
            at(T.NAME) || at(T.TYPE_NAME) -> name(E.BINDER)
            else -> element()
        }
    }

    /** What a bracket or a case holds, such as `suc n`, `(x : A)` or `a, b`. */
    private fun patternGroup(stops: () -> Boolean) {
        var isFirst = true
        while (!atClose() && !stops()) {
            when {
                // The type that follows binds nothing
                atSign(":") -> while (!atClose() && !stops() && b.tokenType !in SEPARATORS) element()
                // `{A = B}` gives the argument that is named `A`
                b.lookAhead(1) === T.SIGN && textAhead(1) == "=" -> {
                    b.advanceLexer()
                    b.advanceLexer()
                }
                // The first of several is a constructor
                isFirst && (at(T.NAME) || at(T.TYPE_NAME)) && startsArgument(b.lookAhead(1)) && !startsBinders() -> name(E.REFERENCE)
                else -> {
                    isFirst = b.tokenType in SEPARATORS
                    patternElement()
                    continue
                }
            }
            isFirst = false
        }
    }

    private fun startsArgument(type: IElementType?) = type === T.NAME || type === T.TYPE_NAME || type === T.NUMBER || type === T.LPAREN ||
        type === T.LBRACE || type === T.SIGN && textAhead(1) == "_"

    private fun brackets(isBinderList: Boolean) {
        val opener = b.tokenType
        bracketed {
            when {
                opener === T.LBRACKET -> cases()
                isBinderList || opener !== T.HOLE_OPEN && startsBinders() ->
                    while (atName()) name(E.BINDER)
            }
            while (!atClose()) element()
        }
    }

    private fun bracketed(contents: () -> Unit) {
        // Generated terms can be nested deeper than the stack allows
        if (depth > MAX_DEPTH) return flatBrackets()
        val closer = PAIRS.getValue(b.tokenType)
        val marker = b.mark()
        b.advanceLexer()
        closers.addLast(closer)
        depth++
        contents()
        depth--
        closers.removeLast()
        if (at(closer)) b.advanceLexer()
        else if (closer !== T.RBRACKET) b.error("'${CLOSER_TEXT[closer]}' expected")
        marker.done(E.BLOCK)
    }

    private fun flatBrackets() {
        var open = 0
        do {
            if (b.tokenType in PAIRS) open++
            if (b.tokenType in CLOSERS) open--
            b.advanceLexer()
        } while (open > 0 && !b.eof())
    }

    /** Whether it is `a b : T`, as in `(a b : T) → ..`. */
    private fun startsBinders(): Boolean {
        val ahead = Ahead()
        for (i in 0..MAX_AHEAD) {
            if (ahead.type !in NAMES && !(ahead.type === T.SIGN && ahead.text == "_")) return i > 0 && ahead.type === T.SIGN && ahead.text == ":"
            ahead.next()
        }
        return false
    }

    /** The `| pattern ↦ term` of an `elim`, or a list's items. */
    private fun cases() {
        while (!atClose()) {
            if (atSign("|")) b.advanceLexer()
            if (!startsCase()) {
                while (!atClose() && !atSign("|")) element()
                continue
            }
            val marker = b.mark()
            val pattern = b.mark()
            patternGroup { atSign("↦") }
            pattern.done(E.PATTERN)
            while (!atClose() && !atSign("|")) element()
            marker.done(E.CASE)
        }
    }

    /** Whether a `↦` ends what stands here, and no `=` is in it, as in a system's `i = 0 ↦ a`. */
    private fun startsCase(): Boolean {
        var open = 0
        val ahead = Ahead()
        for (i in 0 until MAX_PATTERN) {
            val type = ahead.type ?: return false
            when {
                type in PAIRS -> open++
                type in CLOSERS -> if (open-- == 0) return false
                type === T.SIGN && open == 0 -> when (ahead.text) {
                    "↦" -> return true
                    "=", "|" -> return false
                }
            }
            ahead.next()
        }
        return false
    }

    internal companion object {
        const val MAX_DEPTH = 200
        const val MAX_PATTERN = 120

        /** Far more than code has, but looking ahead to the end of a file from each of its lines would take forever. */
        const val MAX_AHEAD = 1000
        private const val MAX_MARKS = 20

        val MARKS = setOf("pub", "abbrev", "axiom", "unfoldable", "instance", "pattern")
        val DECLARATIONS = setOf(
            "data", "record", "mod", "module", "ruleset", "from", "use", "infix", "infixl", "infixr", "instances",
        )
        val KINDS: Map<String?, IElementType> = mapOf(
            "data" to E.DATA, "record" to E.RECORD, "mod" to E.MODULE, "module" to E.MODULE, "ruleset" to E.RULESET,
        )
        val NAMES = setOf(T.NAME, T.TYPE_NAME, T.OPERATOR)
        val SEPARATORS = setOf<IElementType?>(T.COMMA, T.SEMICOLON)
        val PAIRS: Map<IElementType?, IElementType> = mapOf(
            T.LBRACE to T.RBRACE, T.LPAREN to T.RPAREN, T.LBRACKET to T.RBRACKET,
            T.LINSTANCE to T.RINSTANCE, T.HOLE_OPEN to T.HOLE_CLOSE,
        )
        val CLOSER_TEXT: Map<IElementType, String> = mapOf(
            T.RBRACE to "}", T.RPAREN to ")", T.RBRACKET to "]", T.RINSTANCE to "⦄", T.HOLE_CLOSE to "!}",
        )
        val CLOSERS: Set<IElementType?> = CLOSER_TEXT.keys
    }
}
