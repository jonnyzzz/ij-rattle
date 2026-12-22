package com.jonnyzzz.rattle

import com.intellij.lang.ASTNode
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.psi.tree.IElementType
import com.jonnyzzz.rattle.antt.AnttParsing
import com.jonnyzzz.rattle.antt.AnttTokens
import com.jonnyzzz.rattle.RattleElements as E
import com.jonnyzzz.rattle.RattleTokens as T

/**
 * Finds a file's declarations, clauses, patterns and names.
 *
 * It leaves types and expressions as runs of names and brackets, so code that is still being typed,
 * or that a later version of the language adds, does no harm to the declarations around it.
 */
class RattleParser : PsiParser {
    override fun parse(root: IElementType, builder: PsiBuilder): ASTNode {
        val file = builder.mark()
        Parsing(builder).file()
        file.done(root)
        return builder.treeBuilt
    }

    /** What the braces or parentheses around the current token hold. */
    private enum class Inside { CODE, ITEMS, FIELDS, VARIANTS, PARAMETERS, ARMS, ATTRIBUTE }

    private class Parsing(private val b: PsiBuilder) {
        private val antt = AnttParsing(b)
        private val closers = ArrayDeque<IElementType>()
        private var depth = 0

        fun file() {
            while (!b.eof()) run(Inside.ITEMS) { false }
        }

        private fun at(type: IElementType) = b.tokenType === type
        private fun at(type: IElementType, text: String) = b.tokenType === type && b.tokenText == text
        private fun atKeyword(text: String) = at(T.KEYWORD, text)
        private fun atOperator(text: String) = at(T.OPERATOR, text)

        /** Whether it is a bracket that closes one around the current one. */
        private fun atClose() = b.eof() || b.tokenType in closers

        /** Reads up to where [stops] holds, or to the end of the brackets around. */
        private fun run(inside: Inside, stops: () -> Boolean) {
            var startsMember = true
            while (!atClose() && !stops()) {
                val before = b.tokenType
                val offset = b.currentOffset
                element(inside, startsMember)
                startsMember = before === T.COMMA || before === E.ATTRIBUTE || before === T.POUND
                    || startsMember && before === T.KEYWORD
                if (b.currentOffset == offset && !b.eof()) b.advanceLexer()
            }
        }

        private fun element(inside: Inside, startsMember: Boolean) {
            // Code that is typed or generated can be nested deeper than the stack allows
            if (depth > MAX_DEPTH) return flat()
            depth++
            elementHere(inside, startsMember)
            depth--
        }

        /** Skips a token, or a bracket with all that it holds. */
        private fun flat() {
            var open = 0
            do {
                if (b.tokenType in PAIRS) open++
                if (b.tokenType in CLOSERS) open--
                advance()
            } while (open > 0 && !b.eof())
        }

        private fun elementHere(inside: Inside, startsMember: Boolean) {
            val type = b.tokenType
            when {
                startsMember && inside == Inside.ARMS -> while (!atClose()) arm()
                // It holds no declarations, and `item` may read it twice
                inside == Inside.ATTRIBUTE -> when {
                    type in PAIRS -> brackets(inside)
                    type in CLOSERS -> unexpected()
                    type === T.IDENTIFIER -> reference()
                    else -> advance()
                }
                item() -> {}
                atAttribute() -> attribute()
                // `(a, b): (A, B)` and `&[a, b]: &[A; 2]`
                inside == Inside.PARAMETERS && startsMember && (type === T.LPAREN || type === T.LBRACKET || atOperator("&") && b.lookAhead(1) in PAIRS) -> parameter()
                type === T.LBRACE || type === T.LPAREN || type === T.LBRACKET ->
                    brackets(if (inside == Inside.ITEMS) Inside.CODE else if (inside == Inside.CODE) inside else Inside.CODE)
                type === T.CLAUSE_KEYWORD -> clause()
                type === T.IDENTIFIER -> when {
                    startsMember && inside == Inside.FIELDS && b.lookAhead(1) === T.COLON -> member(E.FIELD)
                    startsMember && inside == Inside.VARIANTS -> member(E.VARIANT)
                    startsMember && inside == Inside.PARAMETERS -> parameter()
                    else -> reference()
                }
                type === T.KEYWORD && inside == Inside.PARAMETERS && startsMember && (atKeyword("mut") || atKeyword("ref")) -> parameter()
                type === T.KEYWORD -> keyword()
                type === T.OPERATOR && (atOperator("|") || atOperator("||")) && startsClosure() -> closure()
                type in CLOSERS -> unexpected()
                type != null && type.language === com.jonnyzzz.rattle.antt.AnttLanguage -> antt.element()
                else -> advance()
            }
        }

        private var previous: IElementType? = null
        private var previousText: String? = null

        private fun advance() {
            previous = b.tokenType
            previousText = b.tokenText
            b.advanceLexer()
        }

        private fun unexpected() {
            val marker = b.mark()
            val text = b.tokenText
            advance()
            marker.error("Unexpected '$text'")
        }

        private fun reference() {
            val marker = b.mark()
            advance()
            marker.done(E.REFERENCE)
        }

        private fun brackets(inside: Inside, type: IElementType = E.BLOCK) {
            val closer = PAIRS.getValue(b.tokenType!!)
            val marker = b.mark()
            advance()
            closers.addLast(closer)
            // Those of a clause are Rattle's, and hold AnTT
            if (b.tokenType?.language === com.jonnyzzz.rattle.antt.AnttLanguage) antt.contents { atClose() }
            while (!atClose()) run(inside) { false }
            closers.removeLast()
            if (at(closer)) advance() else b.error("'${CLOSER_TEXT[closer]}' expected")
            marker.done(type)
        }

        private fun atAttribute() = at(T.POUND) &&
            (b.lookAhead(1) === T.LBRACKET || b.lookAhead(1) === T.BANG && b.lookAhead(2) === T.LBRACKET)

        private fun attribute() {
            val marker = b.mark()
            advance()
            if (at(T.BANG)) advance()
            brackets(Inside.ATTRIBUTE)
            marker.done(E.ATTRIBUTE)
        }

        // Declarations

        /** Reads a declaration with its attributes and marks, if there is one. */
        private fun item(): Boolean {
            if (!at(T.POUND) && !at(T.KEYWORD) && !at(T.CLAUSE_KEYWORD) && !at(T.IDENTIFIER)) return false
            if (at(T.IDENTIFIER) && b.tokenText !in ITEM_WORDS) return false
            if (at(T.POUND) && b.lookAhead(1) !== T.LBRACKET) return false

            val marker = b.mark()
            val start = b.currentOffset
            val (before, beforeText) = previous to previousText
            var isRemapped = false
            while (atAttribute()) attribute()
            while (true) {
                if (atKeyword("pub")) {
                    advance()
                    if (at(T.LPAREN)) brackets(Inside.ATTRIBUTE)
                    // An `impl` behind it is an item, not a type such as that of `-> impl A`
                    previous = null
                } else if (atKeyword("unsafe") && b.lookAhead(1) !== T.LBRACE || atKeyword("final")
                    || atKeyword("async") && b.lookAhead(1) === T.KEYWORD
                    || atKeyword("const") && b.lookAhead(1) === T.KEYWORD && !nextIs("_") && !nextIs("mut")
                ) {
                    advance()
                } else if (atKeyword("extern") && (b.lookAhead(1) === T.STRING || nextIs("fn"))) {
                    advance()
                    if (at(T.STRING)) advance()
                } else if (at(T.IDENTIFIER) && b.lookAhead(1) === T.KEYWORD && (b.tokenText == "asm" || b.tokenText == "default")) {
                    b.remapCurrentToken(T.KEYWORD)
                    isRemapped = true
                    advance()
                } else {
                    break
                }
            }
            val type = itemType()
            if (type == null && b.currentOffset > start && !isRemapped) {
                // The attributes or marks of something else. Reading them again for each would take quadratic time.
                marker.drop()
                return true
            }
            if (type == null) {
                marker.rollbackTo()
                previous = before
                previousText = beforeText
                return false
            }
            when (type) {
                E.FUNCTION -> function()
                E.STRUCT -> typeItem(Inside.FIELDS)
                E.ENUM -> typeItem(Inside.VARIANTS)
                E.TRAIT, E.MODULE, E.IMPL -> typeItem(Inside.ITEMS)
                E.USE -> {
                    advance()
                    run(Inside.CODE) { at(T.SEMICOLON) }
                    if (at(T.SEMICOLON)) advance()
                }
                E.GHOST -> ghost()
                E.GHOST_IMPORT -> {
                    advance()
                    brackets(Inside.CODE)
                    if (at(T.SEMICOLON)) advance()
                }
                E.MACRO -> {
                    b.remapCurrentToken(T.KEYWORD)
                    advance()
                    advance()
                    advance()
                    if (b.tokenType in PAIRS) brackets(Inside.CODE)
                    if (at(T.SEMICOLON)) advance()
                }
                else -> { // const, static and type
                    advance()
                    if (atKeyword("mut")) advance()
                    advance()
                    if (atOperator("<")) generics()
                    run(Inside.CODE) { at(T.SEMICOLON) }
                    if (at(T.SEMICOLON)) advance()
                }
            }
            marker.done(type)
            return true
        }

        private fun nextIs(text: String): Boolean {
            val start = b.rawTokenTypeStart(nextRaw())
            return b.originalText.startsWith(text, start) &&
                (start + text.length >= b.originalText.length || !b.originalText[start + text.length].isLetterOrDigit())
        }

        private fun nextRaw(): Int {
            var i = 1
            while (true) {
                val type = b.rawLookup(i) ?: return i
                if (type !== com.intellij.psi.TokenType.WHITE_SPACE && type !in T.COMMENTS) return i
                i++
            }
        }

        private fun itemType(): IElementType? {
            val isNamed = b.lookAhead(1) === T.IDENTIFIER
            return when (b.tokenType) {
                T.CLAUSE_KEYWORD -> when {
                    b.tokenText != "ghost" -> null
                    b.lookAhead(1) === T.LBRACE -> E.GHOST_IMPORT
                    isNamed -> E.GHOST
                    else -> null
                }
                T.IDENTIFIER -> when {
                    b.tokenText == "macro_rules" && b.lookAhead(1) === T.BANG && b.lookAhead(2) === T.IDENTIFIER -> E.MACRO
                    b.tokenText == "union" && isNamed -> E.STRUCT
                    else -> null
                }
                T.KEYWORD -> when (b.tokenText) {
                    "fn" -> if (isNamed) E.FUNCTION else null
                    "struct" -> if (isNamed) E.STRUCT else null
                    "enum" -> if (isNamed) E.ENUM else null
                    "trait" -> if (isNamed) E.TRAIT else null
                    "mod" -> if (isNamed) E.MODULE else null
                    "impl" -> if (previous == null || previous === T.RBRACE || previous === T.SEMICOLON || previous === T.LBRACE
                        || previous === T.RBRACKET || previousText == "unsafe") E.IMPL else null
                    "use" -> E.USE
                    "type" -> if (isNamed) E.TYPE_ALIAS else null
                    "const" -> if (isNamed && b.lookAhead(2) === T.COLON) E.CONSTANT else null
                    "static" -> if (isNamed || nextIs("mut")) E.CONSTANT else null
                    else -> null
                }
                else -> null
            }
        }

        private fun function() {
            advance()
            advance()
            if (atOperator("<")) generics()
            if (at(T.LPAREN)) brackets(Inside.PARAMETERS)
            header(Inside.CODE)
        }

        private fun typeItem(body: Inside) {
            val isImpl = atKeyword("impl")
            if (at(T.IDENTIFIER)) b.remapCurrentToken(T.KEYWORD)
            advance()
            if (!isImpl) advance()
            if (atOperator("<")) generics()
            header(body)
        }

        /** What stands between a name and a body, and then the body or the `;` in its place. */
        private fun header(body: Inside) {
            while (!atClose()) {
                when {
                    at(T.LBRACE) -> return brackets(body)
                    at(T.SEMICOLON) -> return advance()
                    at(T.CLAUSE_KEYWORD) -> if (b.tokenText == "ghost" && b.lookAhead(1) === T.IDENTIFIER) {
                        val marker = b.mark()
                        ghost()
                        marker.done(E.GHOST)
                    } else {
                        clause()
                    }
                    atKeyword("for") && b.lookAhead(1) === T.STRING -> clause()
                    at(T.IDENTIFIER) -> reference()
                    b.tokenType in PAIRS -> brackets(Inside.CODE)
                    b.tokenType in CLOSERS -> return
                    else -> advance()
                }
            }
        }

        /** Such as `ensures name { .. }`. */
        private fun clause() {
            val marker = b.mark()
            advance()
            while (at(T.IDENTIFIER) || at(T.STRING) || at(T.BANG) || atOperator("*") || at(T.COLON)) advance()
            if (at(T.LBRACE)) brackets(Inside.CODE)
            marker.done(E.CLAUSE)
        }

        /** Such as `ghost name: { .. } = { .. };`, or without the `;` where it is a parameter or a field. */
        private fun ghost() {
            advance()
            advance()
            for (sign in listOf(":", "=")) {
                if (at(T.COLON) && sign == ":" || atOperator("=") && sign == "=") {
                    advance()
                    if (at(T.LBRACE)) brackets(Inside.CODE)
                }
            }
            if (at(T.SEMICOLON)) advance()
        }

        private fun generics() {
            var depth = 0
            var startsParameter = false
            while (!atClose() && !at(T.LBRACE) && !at(T.SEMICOLON)) {
                val text = b.tokenText
                when {
                    at(T.OPERATOR) && text == "<" -> { depth++; advance(); startsParameter = depth == 1; continue }
                    at(T.OPERATOR) && (text == ">" || text == ">>") -> {
                        depth -= text.length
                        advance()
                        if (depth <= 0) return
                    }
                    at(T.COMMA) -> { advance(); startsParameter = depth == 1; continue }
                    startsParameter && (atKeyword("const") || at(T.IDENTIFIER) && b.lookAhead(1) === T.IDENTIFIER) -> { advance(); continue }
                    startsParameter && at(T.IDENTIFIER) -> name(E.TYPE_PARAMETER)
                    at(T.IDENTIFIER) -> reference()
                    b.tokenType in PAIRS -> brackets(Inside.CODE)
                    else -> advance()
                }
                startsParameter = false
            }
        }

        private fun name(type: IElementType) {
            val marker = b.mark()
            advance()
            marker.done(type)
        }

        /** A field or a variant. */
        private fun member(type: IElementType) {
            val marker = b.mark()
            advance()
            if (at(T.LBRACE)) brackets(Inside.FIELDS)
            run(Inside.CODE) { at(T.COMMA) }
            marker.done(type)
        }

        private fun parameter() {
            pattern { at(T.COLON) || at(T.COMMA) }
            run(Inside.CODE) { at(T.COMMA) }
        }

        // Code

        private fun keyword() {
            when (b.tokenText) {
                "let" -> let()
                "match" -> {
                    advance()
                    run(Inside.CODE) { at(T.LBRACE) || at(T.SEMICOLON) }
                    if (at(T.LBRACE)) brackets(Inside.ARMS)
                }
                "for" -> if (nextIs("<")) advance() else control(true)
                "if", "while" -> control(false)
                // Its block isn't the body of what stands around it, as in `if let Some(a) = if b { c } else { d } { a }`
                "else", "unsafe", "loop", "const", "async", "move" -> {
                    advance()
                    if (at(T.LBRACE)) brackets(Inside.CODE)
                }
                else -> advance()
            }
        }

        // The bindings end with the body, before an `else` or the next statement. A `let` may stand anywhere in the condition.
        private fun control(loop: Boolean) {
            val marker = b.mark()
            val iterator = if (loop) b.mark() else null
            advance()
            if (loop) pattern { atKeyword("in") || at(T.LBRACE) || at(T.SEMICOLON) }
            run(Inside.CODE) { at(T.LBRACE) || at(T.SEMICOLON) }
            // As in a let initializer, the iterator expression sees the outer names.
            iterator?.done(E.LET)
            if (at(T.LBRACE)) brackets(Inside.CODE)
            marker.done(E.CONTROL)
        }

        private fun let() {
            val isCondition = previousText == "if" || previousText == "while" || previousText == "&&"
            val marker = b.mark()
            advance()
            pattern { at(T.COLON) || atOperator("=") || at(T.SEMICOLON) }
            run(Inside.CODE) { at(T.SEMICOLON) || isCondition && (at(T.LBRACE) || atOperator("&&") || atOperator("=>")) }
            marker.done(E.LET)
        }

        private fun arm() {
            val marker = b.mark()
            while (atAttribute()) attribute()
            pattern { atOperator("=>") || atKeyword("if") }
            // What a guard's `let` binds is in scope in the arm
            if (atKeyword("if")) advance()
            run(Inside.CODE) { atOperator("=>") }
            if (atOperator("=>")) advance()
            if (at(T.LBRACE)) {
                brackets(Inside.CODE)
                // The next arm may follow with no comma, but so may the rest of `{ a }.b()`
                if (at(T.DOT) || atOperator("?")) run(Inside.CODE) { at(T.COMMA) }
            } else {
                run(Inside.CODE) { at(T.COMMA) }
            }
            if (at(T.COMMA)) advance()
            marker.done(E.ARM)
        }

        private fun startsClosure() = when (previous) {
            null, T.LPAREN, T.LBRACKET, T.LBRACE, T.RBRACE, T.COMMA, T.SEMICOLON, T.OPERATOR, T.COLON -> true
            T.KEYWORD -> previousText != "self" && previousText != "Self" && previousText != "true" && previousText != "false"
            else -> false
        }

        private fun closure() {
            if (atOperator("||")) return advance()
            advance()
            while (!atClose() && !atOperator("|")) {
                pattern { at(T.COLON) || at(T.COMMA) || atOperator("|") }
                run(Inside.CODE) { at(T.COMMA) || atOperator("|") }
                if (at(T.COMMA)) advance()
            }
            if (atOperator("|")) {
                advance()
                // It ends the parameters, so a `|` behind it is no closure's
                previous = T.RPAREN
            }
        }

        private fun pattern(stops: () -> Boolean) {
            val marker = b.mark()
            patternContents(stops)
            marker.done(E.PATTERN)
        }

        private fun patternContents(stops: () -> Boolean) {
            while (!atClose() && !stops()) {
                val next = b.lookAhead(1)
                when {
                    b.tokenType in PAIRS && depth > MAX_DEPTH -> flat()
                    b.tokenType in PAIRS -> {
                        val closer = PAIRS.getValue(b.tokenType!!)
                        advance()
                        closers.addLast(closer)
                        depth++
                        patternContents { false }
                        depth--
                        closers.removeLast()
                        if (at(closer)) advance() else b.error("'${CLOSER_TEXT[closer]}' expected")
                    }
                    b.tokenType in CLOSERS -> unexpected()
                    // `None`, `MAX`, `Some(..)`, `io::Error`, and the field of `Point { x: left }`
                    at(T.IDENTIFIER) -> if (b.tokenText!![0].isUpperCase() || next === T.LPAREN || next === T.LBRACE
                        || next === T.BANG || next === T.COLON && !stopsAtColon(stops) || previousText == "::" || nextIs("::")
                    ) reference() else name(E.BINDING)
                    atAttribute() -> attribute()
                    else -> advance()
                }
            }
        }

        /** Whether the `:` behind the current name would end the pattern. */
        private fun stopsAtColon(stops: () -> Boolean): Boolean {
            val marker = b.mark()
            b.advanceLexer()
            val result = stops()
            marker.rollbackTo()
            return result
        }
    }

    internal companion object {
        const val MAX_DEPTH = 200
        val ITEM_WORDS = setOf("macro_rules", "union", "asm", "default")
        val PAIRS: Map<IElementType?, IElementType> = mapOf(
            T.LBRACE to T.RBRACE, T.LPAREN to T.RPAREN, T.LBRACKET to T.RBRACKET,
        )
        val CLOSER_TEXT: Map<IElementType, String> = mapOf(T.RBRACE to "}", T.RPAREN to ")", T.RBRACKET to "]")
        val CLOSERS: Set<IElementType?> = CLOSER_TEXT.keys + setOf(AnttTokens.RBRACE, AnttTokens.HOLE_CLOSE)
    }
}
