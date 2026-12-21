package com.jonnyzzz.rattle

import com.intellij.lexer.Lexer
import com.intellij.psi.TokenType
import com.jonnyzzz.rattle.antt.AnttDeclarations
import com.jonnyzzz.rattle.antt.AnttLexer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LexerTest {
    private fun tokens(lexer: Lexer, text: String): List<String> = buildList {
        lexer.start(text)
        while (lexer.tokenType != null) {
            if (lexer.tokenType != TokenType.WHITE_SPACE) add("${lexer.tokenType} ${lexer.tokenText}")
            lexer.advance()
        }
    }

    private fun rattle(text: String, vararg expected: String) = assertEquals(expected.toList(), tokens(RattleLexer(), text))
    private fun antt(text: String, vararg expected: String) =
        assertEquals(expected.map { "AnTT:$it" }, tokens(AnttLexer(), text))

    @Test
    fun declarationAfterModifiers() {
        val text = "pub\nunfoldable\nf : A"
        assertEquals(listOf("f"), AnttDeclarations.find(text).map { it.name })
    }

    @Test
    fun longNumber() {
        val number = "1" + "_0".repeat(20_000)
        antt(number, "NUMBER $number")
    }

    @Test
    fun commentLinesAreScannedOnce() {
        val source = "-- comment\n".repeat(500) + "f : A"
        val text = object : CharSequence by source {
            var reads = 0
            override fun get(index: Int): Char {
                reads++
                return source[index]
            }
        }
        assertEquals("f", AnttDeclarations.find(text).single().name)
        assertTrue("Read ${text.reads} characters", text.reads < source.length * 20)
    }

    @Test
    fun clauseHoldsAntt() = rattle(
        "ensures sum { x'.0 ≡ \"}\" {- } -} } { x }",
        "Rattle:CLAUSE_KEYWORD ensures", "Rattle:IDENTIFIER sum", "Rattle:{ {",
        "AnTT:NAME x'", "AnTT:. .", "AnTT:NUMBER 0", "AnTT:OPERATOR ≡", "AnTT:STRING \"}\"", "AnTT:BLOCK_COMMENT {- } -}",
        "Rattle:} }", "Rattle:{ {", "Rattle:IDENTIFIER x", "Rattle:} }",
    )

    @Test
    fun ghostMemberHasTwoClauses() = rattle(
        "ghost a: { ℕ } = { 1 }; f",
        "Rattle:CLAUSE_KEYWORD ghost", "Rattle:IDENTIFIER a", "Rattle:: :", "Rattle:{ {", "AnTT:TYPE_NAME ℕ", "Rattle:} }",
        "Rattle:OPERATOR =", "Rattle:{ {", "AnTT:NUMBER 1", "Rattle:} }", "Rattle:; ;", "Rattle:IDENTIFIER f",
    )

    @Test
    fun bodyFollowsGhostParameter() = rattle(
        "ghost a: { ℕ } { f }",
        "Rattle:CLAUSE_KEYWORD ghost", "Rattle:IDENTIFIER a", "Rattle:: :", "Rattle:{ {", "AnTT:TYPE_NAME ℕ", "Rattle:} }",
        "Rattle:{ {", "Rattle:IDENTIFIER f", "Rattle:} }",
    )

    @Test
    fun clauseWordsAreNamesElsewhere() {
        rattle("if spec { a }", "Rattle:KEYWORD if", "Rattle:IDENTIFIER spec", "Rattle:{ {", "Rattle:IDENTIFIER a", "Rattle:} }")
        rattle("x.always = 1", "Rattle:IDENTIFIER x", "Rattle:. .", "Rattle:IDENTIFIER always", "Rattle:OPERATOR =", "Rattle:NUMBER 1")
        rattle(") total_if { ⊤ }", "Rattle:) )", "Rattle:CLAUSE_KEYWORD total_if", "Rattle:{ {", "AnTT:OPERATOR ⊤", "Rattle:} }")
        rattle("!\nspec { ⊤ }", "Rattle:! !", "Rattle:CLAUSE_KEYWORD spec", "Rattle:{ {", "AnTT:OPERATOR ⊤", "Rattle:} }")
        rattle("prove! { ⊤ }", "Rattle:CLAUSE_KEYWORD prove", "Rattle:! !", "Rattle:{ {", "AnTT:OPERATOR ⊤", "Rattle:} }")
    }

    @Test
    fun quotes() = rattle(
        """'a 'b' '\'' '\u{1F600}' '😀' b'x' "\"" r#"a"b"# br"\" c"z" r#type""",
        "Rattle:LIFETIME 'a", "Rattle:CHAR 'b'", "Rattle:CHAR '\\''", "Rattle:CHAR '\\u{1F600}'", "Rattle:CHAR '😀'",
        "Rattle:CHAR b'x'", "Rattle:STRING \"\\\"\"", "Rattle:STRING r#\"a\"b\"#", "Rattle:STRING br\"\\\"", "Rattle:STRING c\"z\"",
        "Rattle:IDENTIFIER r#type",
    )

    @Test
    fun numbers() = rattle(
        "0x1f_u8 1.5e-3 1..2 1.max 1.",
        "Rattle:NUMBER 0x1f_u8", "Rattle:NUMBER 1.5e-3", "Rattle:NUMBER 1", "Rattle:OPERATOR ..", "Rattle:NUMBER 2",
        "Rattle:NUMBER 1", "Rattle:. .", "Rattle:IDENTIFIER max", "Rattle:NUMBER 1.",
    )

    @Test
    fun comments() = rattle(
        "/* a /* b */ c */ /// d\n//// e\n//! f",
        "Rattle:BLOCK_COMMENT /* a /* b */ c */", "Rattle:DOC_COMMENT /// d", "Rattle:LINE_COMMENT //// e", "Rattle:DOC_COMMENT //! f",
    )

    @Test
    fun unclosedStringEndsOnItsLine() = rattle("\"ab\nfn", "Rattle:STRING \"ab", "Rattle:KEYWORD fn")

    @Test
    fun anttNames() = antt(
        "map-++ x--y [] [ in' in.x x.in «in» +_comm -- z",
        "NAME map-++", "NAME x--y", "OPERATOR []", "[ [", "NAME in'", "NAME in", ". .", "NAME x", "NAME x", ". .", "NAME in",
        "NAME «in»", "NAME +_comm", "LINE_COMMENT -- z",
    )

    @Test
    fun anttHolesAndNumbers() = antt(
        "? ?a even? {! e !} b'a' b'\\n' b'ab 0b101 1_000 3kg M.{!}",
        "HOLE ?", "HOLE ?a", "NAME even?", "{! {!", "NAME e", "!} !}", "NUMBER b'a'", "NUMBER b'\\n'", "NAME b'ab",
        "NUMBER 0b101", "NUMBER 1_000", "NAME 3kg", "TYPE_NAME M", ". .", "{ {", "OPERATOR !", "} }",
    )

    @Test
    fun anttWordsOfDeclarations() {
        antt("pub from a use b", "KEYWORD pub", "KEYWORD from", "NAME a", "KEYWORD use", "NAME b")
        antt("f from b", "NAME f", "NAME from", "NAME b")
        antt("from : A", "NAME from", "SIGN :", "TYPE_NAME A")
        antt("instance m : A", "KEYWORD instance", "NAME m", "SIGN :", "TYPE_NAME A")
        antt("pattern abbrev p", "KEYWORD pattern", "KEYWORD abbrev", "NAME p")
    }
}
