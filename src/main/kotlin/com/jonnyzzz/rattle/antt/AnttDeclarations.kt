package com.jonnyzzz.rattle.antt

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.jonnyzzz.rattle.antt.AnttTokens as T

/**
 * Lists what a file declares from the starts of its lines, by the rule of [AnttParsing], and leaves its terms unread.
 *
 * Rattle has some 900 MB of proofs, which take too long to parse for an index. A line inside a term's brackets may look
 * like a declaration here, so what uses the index has to look at the file's PSI in the end.
 */
internal object AnttDeclarations {
    class Declaration(val name: String, val offset: Int, val isField: Boolean)

    private class Block(val column: Int, val isRecord: Boolean)

    fun find(text: CharSequence): List<Declaration> = Scan(text).run()

    private class Scan(private val text: CharSequence) {
        private val found = mutableListOf<Declaration>()
        private val blocks = ArrayDeque<Block>()
        private val end = IntArray(1)
        private var scannedThrough = -1
        private var start = 0
        private var type: IElementType? = null

        fun run(): List<Declaration> {
            var line = 0
            var comment = indexOf("{-", 0)
            while (line < text.length) {
                ProgressManager.checkCanceled()
                var first = line
                while (first < text.length && text[first] == ' ') first++
                declaration(first, first - line)

                var lineEnd = indexOf("\n", line)
                if (comment < lineEnd) {
                    // The line may start a comment that goes on over the next ones
                    var i = line
                    while (i < lineEnd) {
                        val type = AnttScanner.scan(text, i, text.length, end)
                        i = end[0]
                        if (type === T.BLOCK_COMMENT && i > lineEnd) lineEnd = indexOf("\n", i)
                    }
                    comment = indexOf("{-", lineEnd)
                }
                line = lineEnd + 1
            }
            return found
        }

        private fun indexOf(what: String, from: Int): Int = text.indexOf(what, from).let { if (it < 0) text.length else it }

        private var isOnNewLine = false

        private fun read(from: Int) {
            start = from
            isOnNewLine = false
            while (start < text.length) {
                type = AnttScanner.scan(text, start, text.length, end)
                if (type !== TokenType.WHITE_SPACE && type !in T.COMMENTS) return
                for (i in start until end[0]) if (text[i] == '\n') isOnNewLine = true
                start = end[0]
            }
            type = null
        }

        private fun next() = read(end[0])
        private fun word() = text.subSequence(start, end[0]).toString()

        private fun declaration(first: Int, column: Int) {
            if (first <= scannedThrough || first >= text.length || text[first] == '\n' || text[first] == '(') return
            // Skipping comments here would read every remaining comment line again.
            start = first
            isOnNewLine = false
            type = AnttScanner.scan(text, first, text.length, end)
            if (type in T.COMMENTS || type === TokenType.WHITE_SPACE) return
            // Modifiers and the declaration may each start a line.
            while (type === T.KEYWORD && word() in AnttParsing.MARKS) {
                next()
                scannedThrough = start
            }
            if (type === T.KEYWORD) {
                val word = word()
                if (word !in AnttParsing.KINDS) return
                next()
                val isNamed = type in AnttParsing.NAMES
                if (isNamed) add(word(), start, column)
                enter(column, word == "record")
                return
            }

            val names = mutableListOf<Pair<String, Int>>()
            while (type in AnttParsing.NAMES || type === T.NUMBER) {
                // The next line starts a declaration of its own
                if (names.isNotEmpty() && isOnNewLine || names.size > AnttParsing.MAX_AHEAD) return
                names.add(word() to start)
                next()
            }
            if (names.isEmpty()) return
            if (type === T.LBRACE) {
                var open = 0
                var count = 0
                do {
                    if (count++ > AnttParsing.MAX_AHEAD) return
                    if (type === T.LBRACE) open++
                    if (type === T.RBRACE) open--
                    next()
                } while (open > 0 && type != null)
            }
            if (type !== T.SIGN || word() != ":") return
            for ((name, offset) in names) add(name, offset, column)
            enter(column, false)
        }

        private fun add(name: String, offset: Int, column: Int) {
            while (blocks.isNotEmpty() && blocks.last().column >= column) blocks.removeLast()
            found.add(Declaration(name.removeSurrounding("«", "»"), offset, blocks.lastOrNull()?.isRecord == true))
        }

        private fun enter(column: Int, isRecord: Boolean) {
            while (blocks.isNotEmpty() && blocks.last().column >= column) blocks.removeLast()
            blocks.addLast(Block(column, isRecord))
        }
    }
}
