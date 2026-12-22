package com.jonnyzzz.rattle.features

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleTokens
import com.jonnyzzz.rattle.psi.ReferenceElement
import com.jonnyzzz.rattle.psi.back
import com.jonnyzzz.rattle.psi.next

/** A whole expression in the body of a function: some neighbours in the PSI, which has no tree of expressions. */
class Expression(val parts: List<PsiElement>, /** The first part of the statement around it. */ val statement: PsiElement) {
    val range: TextRange get() = TextRange(parts.first().textRange.startOffset, parts.last().textRange.endOffset)
}

/** Finds expressions whose value can be computed right before their statement. It leaves out all that it isn't sure of. */
object Expressions {
    fun at(file: PsiFile, range: TextRange): Expression? {
        var first = file.findElementAt(range.startOffset) ?: return null
        while (first.parent !is PsiFile && first.parent.textRange.let { it.startOffset == range.startOffset && it.endOffset <= range.endOffset }) first = first.parent
        val parts = generateSequence(first) { next(it) }.takeWhile { it.textRange.endOffset <= range.endOffset }.toList()
        if (parts.isEmpty() || first.textRange.startOffset != range.startOffset || parts.last().textRange.endOffset != range.endOffset) return null
        return expression(parts)
    }

    /** Those around [offset], the smallest first. */
    fun around(file: PsiFile, offset: Int): List<Expression> {
        val found = ArrayList<Expression>()
        // At the end of a name, the caret stands in front of what follows it
        var part = file.findElementAt(offset)?.takeIf { it.text.first().let { first -> first.isLetterOrDigit() || first == '_' || first == '"' } }
            ?: file.findElementAt(maxOf(0, offset - 1))
        while (part != null && part.elementType !== RattleElements.FUNCTION && part !is PsiFile) {
            val before = generateSequence(part) { back(it) }.takeWhile { !isBoundary(it) || it === part }.take(MAX_PARTS).toList()
            val after = generateSequence(part) { next(it) }.takeWhile { !isBoundary(it) || it === part }.take(MAX_PARTS).toList()
            for (start in before.indices) for (end in after.indices) {
                expression(before.subList(1, start + 1).asReversed() + after.subList(0, end + 1))?.let(found::add)
            }
            part = part.parent
        }
        return found.distinctBy { it.range }.sortedBy { it.range.length }
    }

    private fun isBoundary(part: PsiElement) = part.elementType === RattleTokens.SEMICOLON || part.elementType === RattleTokens.COMMA

    private fun expression(parts: List<PsiElement>): Expression? {
        val strength = strength(parts) ?: return null
        if (!fitsBehind(back(parts.first()), parts.first(), strength) || !fitsBefore(next(parts.last()), strength)) return null
        return statement(parts.first())?.let { Expression(parts, it) }
    }

    // What is an expression

    /** How strongly the weakest operator of [parts] binds, or null if they are no expression. */
    private fun strength(parts: List<PsiElement>): Int? {
        var weakest = POSTFIX
        var i = 0
        fun text() = parts.getOrNull(i)?.text
        while (true) {
            while (text() in PREFIXES) {
                if (text()!!.startsWith("&") && parts.getOrNull(i + 1)?.text == "mut") i++
                weakest = minOf(weakest, PREFIX)
                i++
            }
            var isPath = isName(parts.getOrNull(i))
            if (!isPath && !isLiteral(parts.getOrNull(i)) && !isBrackets(parts.getOrNull(i), "(", "[")) return null
            i++
            while (i < parts.size) {
                val part = parts[i]
                if (part.elementType === RattleTokens.DOT) {
                    if (parts.getOrNull(i + 1).let { it !is ReferenceElement && it.elementType !== RattleTokens.NUMBER }) return null
                    isPath = false
                    i += 2
                } else if (isPath && part.text == "::") {
                    i++
                    if (text() == "<") {
                        i = parts.indexOfFirst { it.textRange.startOffset >= (closing(parts, i) ?: return null) }.takeIf { it >= 0 } ?: parts.size
                    } else if (isName(parts.getOrNull(i))) i++ else return null
                } else if (isPath && part.elementType === RattleTokens.BANG) {
                    if (!isBrackets(parts.getOrNull(i + 1), "(", "[")) return null
                    isPath = false
                    i += 2
                } else if (part.text == "?" || isBrackets(part, "(", "[")) {
                    isPath = false
                    i++
                } else if (isPath && isLiteralOf(part)) {
                    isPath = false
                    i++
                } else break
            }
            while (text() == "as") {
                if (parts.getOrNull(i + 1) !is ReferenceElement || parts.getOrNull(i + 2)?.text.let { it == "::" || it == "<" }) return null
                weakest = minOf(weakest, CAST)
                i += 2
            }
            if (i == parts.size) return weakest
            weakest = minOf(weakest, BINARY[text()]?.takeIf { parts[i].elementType === RattleTokens.OPERATOR } ?: return null)
            i++
        }
    }

    /** Where the arguments that start at [start] end. */
    private fun closing(parts: List<PsiElement>, start: Int): Int? {
        var angles = 0
        for (part in parts.drop(start)) {
            when (part.text) {
                "<" -> angles++
                ">" -> angles--
                ">>" -> angles -= 2
            }
            if (angles <= 0) return part.textRange.endOffset
        }
        return null
    }

    private fun isName(part: PsiElement?) = part is ReferenceElement || part.elementType === RattleTokens.KEYWORD && part?.text in PATH_WORDS
    private fun isLiteral(part: PsiElement?) = part.elementType.let { it === RattleTokens.NUMBER || it in RattleTokens.STRINGS } || part?.text == "true" || part?.text == "false"
    private fun isBrackets(part: PsiElement?, vararg kinds: String) = part.elementType === RattleElements.BLOCK && part!!.firstChild.text in kinds

    /** The braces of `P { a: 1 }`, and not those in `if p { .. }`. */
    private fun isLiteralOf(part: PsiElement): Boolean {
        if (!isBrackets(part, "{") || part.parent.elementType === RattleElements.CONTROL) return false
        val head = generateSequence(back(part)) { back(it) }.takeWhile { !isBoundary(it) && !isBrackets(it, "{") }
        return back(part)?.text?.first()?.isUpperCase() == true && head.none { it.elementType === RattleTokens.KEYWORD && it.text in HEADS }
    }

    // What may stand around it

    private fun fitsBehind(before: PsiElement?, first: PsiElement, strength: Int): Boolean {
        if (before == null) return false
        val text = before.text
        return when {
            before.elementType === RattleElements.BLOCK || before.elementType === RattleElements.LET || before.elementType === RattleElements.CONTROL ||
                before.elementType === RattleElements.CLAUSE -> first.parent.let { isBrackets(it, "{") } && (isBrackets(before, "{") || before.elementType !== RattleElements.BLOCK)
            before.elementType === RattleTokens.LPAREN || before.elementType === RattleTokens.LBRACKET || before.elementType === RattleTokens.LBRACE || isBoundary(before) -> true
            before.elementType === RattleTokens.COLON -> isBrackets(first.parent, "{") && isLiteralOf(first.parent)
            before.elementType === RattleTokens.KEYWORD -> text in BEFORE
            text == "=" || text in ASSIGNMENTS -> true
            before.elementType !== RattleTokens.OPERATOR && before.elementType !== RattleTokens.BANG -> false
            isPrefix(before) -> !text.startsWith("&") && strength >= PREFIX
            else -> strength > (BINARY[text] ?: return false)
        }
    }

    private fun fitsBefore(after: PsiElement?, strength: Int): Boolean {
        if (after == null) return true
        val text = after.text
        return when {
            after.elementType === RattleTokens.COLON || text == "::" || text == "=" || text in ASSIGNMENTS || after.elementType === RattleTokens.BANG -> false
            after.elementType === RattleTokens.DOT || text == "?" -> strength == POSTFIX
            isBrackets(after, "(", "[") -> false
            isBrackets(after, "{") -> !isLiteralOf(after)
            text == "as" -> strength >= CAST
            after.elementType === RattleTokens.OPERATOR -> text != "=>" && strength >= (BINARY[text] ?: return text == "..")
            else -> true
        }
    }

    /** Whether an operator stands where an operand would. */
    private fun isPrefix(operator: PsiElement): Boolean {
        val before = back(operator) ?: return true
        return !(isName(before) || isLiteral(before) || isBrackets(before, "(", "[") || before.text == "?" || before.text == ">" && operator.text in PREFIXES && next(operator) == null)
    }

    // Its statement

    private fun statement(first: PsiElement): PsiElement? {
        var part = first
        while (true) {
            // What stands before it in the statement or the argument
            for (before in generateSequence(back(part)) { back(it) }.takeWhile { !isBoundary(it) && !(isBrackets(it.parent, "{") && isStatement(it)) }) {
                if (before.elementType === RattleElements.PATTERN && before.parent.elementType !== RattleElements.LET && before.parent.elementType !== RattleElements.CONTROL) return null
                if (before.text == "||" || before.text == "&&" || before.text == "|" && isPrefix(before) || before.text == "else") return null
            }
            val parent = part.parent ?: return null
            when (parent.elementType) {
                RattleElements.LET -> if (generateSequence(back(part)) { back(it) }.none { it.text == "=" }) return null
                RattleElements.CONTROL -> if (parent.firstChild.text == "while" || generateSequence(parent.firstChild) { next(it) }.takeWhile { it !== part }.any { it.text == "while" }) return null
                RattleElements.BLOCK -> {
                    if (isBrackets(parent, "{") && !isLiteralOf(parent)) return if (isBody(parent)) start(part) else null
                    if (back(parent).elementType === RattleTokens.BANG && back(back(parent))?.text !in MACROS) return null
                }
                else -> return null
            }
            part = parent
        }
    }

    private fun isStatement(part: PsiElement) =
        part.elementType.let { it === RattleElements.LET || it === RattleElements.CONTROL || it === RattleElements.CLAUSE } || isBrackets(part, "{") && !isLiteralOf(part)

    private fun start(part: PsiElement): PsiElement {
        var start = part
        while (true) {
            val before = back(start) ?: return start
            if (isBoundary(before) || before.elementType === RattleTokens.LBRACE || isStatement(before)) return start
            start = before
        }
    }

    /** Whether [block] has statements, and belongs to a function. */
    private fun isBody(block: PsiElement): Boolean {
        val head = generateSequence(back(block)) { back(it) }.takeWhile { !isBoundary(it) && !isStatement(it) }
        if (head.any { it.text == "match" || it.elementType === RattleTokens.BANG }) return false
        var parent = block.parent
        while (parent != null && parent !is PsiFile) {
            when (parent.elementType) {
                RattleElements.FUNCTION -> return true
                RattleElements.CLAUSE, RattleElements.MACRO, RattleElements.GHOST, RattleElements.CONSTANT -> return false
            }
            parent = parent.parent
        }
        return false
    }

    private const val MAX_PARTS = 40
    private const val POSTFIX = 12
    private const val PREFIX = 11
    private const val CAST = 10
    private val BINARY = mapOf(
        "*" to 9, "/" to 9, "%" to 9, "+" to 8, "-" to 8, "<<" to 7, ">>" to 7, "&" to 6, "^" to 5, "|" to 4,
        "==" to 3, "!=" to 3, "<" to 3, ">" to 3, "<=" to 3, ">=" to 3, "&&" to 2, "||" to 1,
    )
    private val PREFIXES = setOf("-", "!", "*", "&", "&&")
    private val ASSIGNMENTS = setOf("+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=")
    private val PATH_WORDS = setOf("self", "Self", "crate", "super")
    private val HEADS = setOf("if", "while", "match", "for")
    private val BEFORE = setOf("return", "if", "match", "in", "break")

    /** Those whose arguments are expressions. */
    private val MACROS = setOf(
        "assert", "assert_eq", "assert_ne", "debug_assert", "debug_assert_eq", "debug_assert_ne", "print", "println", "eprint", "eprintln",
        "format", "write", "writeln", "panic", "vec", "dbg",
    )
}
