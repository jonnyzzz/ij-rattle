package com.jonnyzzz.rattle

import com.intellij.lexer.Lexer
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.jonnyzzz.rattle.antt.AnttLexer
import com.jonnyzzz.rattle.antt.AnttTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText

/** Runs the lexers on all of Rattle's own sources, if the build is told where they are. */
class SourcesTest {
    private val brackets = mapOf<IElementType, IElementType>(
        RattleTokens.LBRACE to RattleTokens.RBRACE,
        RattleTokens.LPAREN to RattleTokens.RPAREN,
        RattleTokens.LBRACKET to RattleTokens.RBRACKET,
        AnttTokens.LBRACE to AnttTokens.RBRACE,
        AnttTokens.LPAREN to AnttTokens.RPAREN,
        AnttTokens.LINSTANCE to AnttTokens.RINSTANCE,
        AnttTokens.HOLE_OPEN to AnttTokens.HOLE_CLOSE,
    )

    @Test
    fun rattle() = check("rt", ::RattleLexer)

    @Test
    fun antt() = check("antt", ::AnttLexer)

    private fun check(extension: String, newLexer: () -> Lexer) {
        val root = System.getProperty("rattle.sources")
        assumeTrue("Needs -PrattleSources", root != null)
        val files = Files.walk(Path.of(root)).use { paths -> paths.filter { it.extension == extension && Files.isRegularFile(it) }.toList() }
        assertTrue("No .$extension files in $root", files.isNotEmpty())

        val problems = files.parallelStream().map { file -> problem(newLexer(), file.readText())?.let { "$file: $it" } }
            .filter { it != null }.toList()
        println("Checked ${files.size} .$extension files, ${problems.size} with problems")
        problems.forEach { println("PROBLEM $it") }
        // Some of the tests there are of errors
        val unexpected = problems.filterNot { "/tests/" in it!! || "/fixtures/" in it }
        assertEquals(unexpected.joinToString("\n"), 0, unexpected.size)
    }

    private fun problem(lexer: Lexer, text: String): String? {
        val open = ArrayDeque<IElementType>()
        var end = 0
        lexer.start(text)
        while (true) {
            val type = lexer.tokenType ?: break
            fun here(what: String) = "$what at line ${text.substring(0, lexer.tokenStart).count { it == '\n' } + 1}: '${lexer.tokenText.take(40)}'"

            if (lexer.tokenStart != end || lexer.tokenEnd <= end) return here("gap or empty token")
            end = lexer.tokenEnd
            if (type == TokenType.BAD_CHARACTER) return here("bad character")
            val closer = brackets[type]
            if (closer != null) open.addLast(closer)
            else if (type in brackets.values && open.removeLastOrNull() != type) return here("unpaired $type")
            lexer.advance()
        }
        return if (end != text.length) "ends at $end of ${text.length}" else open.lastOrNull()?.let { "unclosed, $it expected" }
    }
}
