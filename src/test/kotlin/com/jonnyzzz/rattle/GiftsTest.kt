package com.jonnyzzz.rattle

import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiPolyVariantReference
import com.intellij.psi.TokenType
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.ReferenceElement
import java.io.File

/**
 * The theorems on the gift cards of https://ratchet-ide.dev/gift.html, `website/proofs/src` in https://github.com/jonnyzzz/ratchet-ide. The cards say "Read this proof in your IDE", so the plugin has to show each
 * of them right: no errors, each name leads to where it is from, and the page has the plugin's own colors.
 *
 * It runs only with `-PgiftProofs=../ratchet-ide/website/proofs`, as in the workflow "Rattle sources" here and "Gift proofs" there.
 * With `-PrattleSources=../rattle` the names lead to AnTT's real library, and without it to a stand-in for the few names that the theorems use.
 */
class GiftsTest : BasePlatformTestCase() {
    private val library = System.getProperty("rattle.sources")?.let { File(it, "antt/lib") }?.takeIf { it.isDirectory }

    override fun shouldRunTest(): Boolean = System.getProperty("gift.proofs") != null && super.shouldRunTest()

    override fun setUp() {
        super.setUp()
        for (file in File(PROOFS, "src").listFiles()!!.filter { it.extension == "antt" && it.name != "Lib.antt" }) myFixture.addFileToProject("gifts/src/${file.name}", file.readText())
        myFixture.addFileToProject("gifts/antt-project.json", File(PROOFS, "antt-project.json").readText())
        if (library == null) for ((path, text) in STAND_IN) myFixture.addFileToProject("std/$path", text)
        else for (file in File(library, "src").walk().filter { it.isFile && it.extension == "antt" }) myFixture.addFileToProject("std/src/${file.relativeTo(File(library, "src")).invariantSeparatorsPath}", file.readText())
        if (library != null) myFixture.addFileToProject("std/antt-project.json", """{"name": "std"}""")
    }

    private fun names(): List<String> = File(PROOFS, "src").listFiles()!!.map { it.nameWithoutExtension }.filter { it != "Lib" }.sorted()

    private fun file(name: String): PsiFile = PsiManager.getInstance(project).findFile(myFixture.findFileInTempDir("gifts/src/$name.antt"))!!

    /** Where the name at the `|` in [place] leads, as `file: name`. */
    private fun target(name: String, place: String): List<String> {
        val file = file(name)
        // Not in the comments at the top, which repeat the statement
        val start = file.text.indexOf(place.replace("|", ""), file.text.indexOf("\npub ").coerceAtMost(file.text.indexOf("\nabbrev ").takeIf { it >= 0 } ?: Int.MAX_VALUE))
        assertTrue("No '$place' in $name", start >= 0)
        val reference = file.findReferenceAt(start + place.indexOf('|')) as? PsiPolyVariantReference ?: return listOf("no reference")
        return reference.multiResolve(false).mapNotNull { it.element }.map { it.containingFile.virtualFile.place() + ": " + (it as? NamedElement)?.name }
    }

    private fun VirtualFile.place(): String = path.substringAfter("/src/").removePrefix("gifts/src/").removePrefix("std/src/").let { if ("/std/" in path) "std/$it" else it }

    /** The text of the card's definition, the last one in the file, as pairs of a color's name and a text. White space has no color. */
    private fun shown(name: String): List<Pair<String, String>> {
        val file = file(name)
        val text = file.text.trimEnd()
        val start = text.lastIndexOf("\npub ") + "\npub ".length
        myFixture.openFileInEditor(file.virtualFile)
        val byMeaning = myFixture.doHighlighting().filter { it.forcedTextAttributesKey != null }.associate { TextRange(it.startOffset, it.endOffset) to it.forcedTextAttributesKey }
        val highlighter = SyntaxHighlighterFactory.getSyntaxHighlighter(file.fileType, project, file.virtualFile)!!
        val lexer = highlighter.highlightingLexer
        lexer.start(text)
        return buildList {
            while (lexer.tokenType != null) {
                val range = TextRange(lexer.tokenStart, lexer.tokenEnd)
                if (range.startOffset >= start) {
                    val key: TextAttributesKey? = byMeaning[range] ?: highlighter.getTokenHighlights(lexer.tokenType!!).lastOrNull()
                    add((if (lexer.tokenType === TokenType.WHITE_SPACE) "" else key?.externalName ?: "") to range.substring(text))
                }
                lexer.advance()
            }
        }
    }

    /** A definition's name has one color where it is defined, and another where the proof uses it again. */
    private fun String.colors(vararg pairs: Pair<String, String>) {
        val shown = shown(this).groupBy({ it.second }, { it.first }).mapValues { it.value.toSet() }
        for ((text, color) in pairs) assertEquals("The color of '$text' in $this", color.split(" ").map { "ANTT_$it" }.toSet(), shown[text])
    }

    private fun String.leads(vararg pairs: Pair<String, String>) {
        for ((place, expected) in pairs) assertEquals("In $this: $place", listOf(expected), target(this, place))
    }

    // One for each theorem

    fun testNextYear() {
        "NextYear".colors("next_year" to "DECLARATION", "n" to "VARIABLE", "ℕ" to "TYPE", "<" to "OPERATOR", "suc" to "NAME", "le_refl" to "NAME", "→" to "OPERATOR", "(" to "BRACKETS")
        "NextYear".leads(
            "→ |n < suc n" to "NextYear.antt: n", "n |< suc n" to "std/Nat.antt: ◌<◌", "< |suc n" to "std/Nat.antt: suc", "(n : |ℕ)" to "std/Nat.antt: ℕ",
            "\n|next_year n =" to "NextYear.antt: next_year", "= |le_refl (suc n)" to "std/Nat.antt: le_refl", "(suc |n)" to "NextYear.antt: n",
        )
    }

    fun testWhoWritesFirst() {
        "WhoWritesFirst".colors("who_writes_first" to "DECLARATION", "a" to "VARIABLE", "b" to "VARIABLE", "ℕ" to "TYPE", "+" to "OPERATOR", "≡" to "OPERATOR", "add_comm" to "NAME")
        "WhoWritesFirst".leads(
            "→ |a + b" to "WhoWritesFirst.antt: a", "≡ |b + a" to "WhoWritesFirst.antt: b", "a |+ b ≡" to "std/Nat.antt: ◌+◌", "b |≡ b" to "std/Path.antt: ◌≡◌",
            "= |add_comm a b" to "std/Nat.antt: add_comm",
        )
    }

    fun testYouAreYou() {
        "YouAreYou".colors("you_are_you" to "DECLARATION", "you" to "VARIABLE", "Person" to "VARIABLE", "Type" to "KEYWORD", "0" to "NUMBER", "≡" to "OPERATOR", "refl" to "NAME")
        "YouAreYou".leads(
            "→ |you ≡ you" to "YouAreYou.antt: you", "(you : |Person)" to "YouAreYou.antt: Person", "you |≡ you" to "std/Path.antt: ◌≡◌", "you = |refl" to "std/Path.antt: refl",
        )
    }

    fun testRightWayUp() {
        "RightWayUp".colors("right_way_up" to "DECLARATION NAME", "A" to "VARIABLE", "xs" to "VARIABLE", "ys" to "VARIABLE", "x" to "VARIABLE", "List" to "TYPE", "[]" to "OPERATOR", "∷" to "OPERATOR", "λ" to "KEYWORD",
            "reverse" to "NAME", "last_comes_first" to "NAME", "ap" to "NAME", "∙" to "OPERATOR")
        "RightWayUp".leads(
            "→ |reverse (reverse xs) ≡ xs" to "RightWayUp.antt: reverse", "reverse (|reverse xs) ≡ xs" to "RightWayUp.antt: reverse", "right_way_up |[] = refl" to "std/List/Defs.antt: []",
            "  |last_comes_first (reverse xs) x" to "RightWayUp.antt: last_comes_first", "(λ ys. x |∷ ys)" to "std/List/Defs.antt: ◌∷◌", "(λ ys. x ∷ |ys)" to "RightWayUp.antt: ys",
            "|∙ ap (λ ys" to "std/Path.antt: ◌∙◌", "∙ |ap (λ ys" to "std/Path.antt: ap", "(|right_way_up xs)" to "RightWayUp.antt: right_way_up", "reverse xs |++ (x" to "std/List/Defs.antt: ◌++◌",
        )
    }

    fun testNobodyIsLost() {
        "NobodyIsLost".colors("nobody_is_lost" to "DECLARATION NAME", "xs" to "VARIABLE", "x" to "VARIABLE", "sort" to "NAME", "List" to "TYPE", "Perm" to "TYPE", "insert_perm" to "NAME", "[]" to "OPERATOR", "∷" to "OPERATOR")
        "NobodyIsLost".leads(
            "→ Perm (|sort xs) xs" to "NobodyIsLost.antt: sort", "→ |Perm (sort xs) xs" to "std/List/Permutation.antt: Perm", "  Perm.|trans\n" to "std/List/Permutation.antt: trans",
            "\n    (|insert_perm x (sort xs))" to "NobodyIsLost.antt: insert_perm", "(Perm.|cons x (nobody" to "std/List/Permutation.antt: cons", "= |ite (dec_le x y)" to "std/Logic.antt: ite",
            "(|dec_le x y) (x" to "std/Nat.antt: dec_le", "(x |≤ y)" to "std/Nat.antt: ◌≤◌", "sort (x ∷ xs) = |insert x" to "NobodyIsLost.antt: insert", "Perm.|swap x y ys" to "std/List/Permutation.antt: swap",
        )
    }

    // For all of them, also those that others add

    fun testNoErrors() {
        for (name in names()) {
            assertEmpty("In $name", PsiTreeUtil.findChildrenOfType(file(name), PsiErrorElement::class.java).map { "${it.errorDescription} at '${it.parent.text.take(60)}'" })
            myFixture.openFileInEditor(file(name).virtualFile)
            assertEmpty("In $name", myFixture.doHighlighting().filter { it.severity >= com.intellij.lang.annotation.HighlightSeverity.WEAK_WARNING }.map { "${it.description} at '${it.text}'" })
        }
    }

    /** The stand-in has only what the five first theorems use, so for others this needs the real library. */
    fun testEachNameLeadsSomewhere() {
        for (name in if (library != null) names() else names().filter { it in OURS }) {
            val lost = PsiTreeUtil.findChildrenOfType(file(name), ReferenceElement::class.java)
                .filter { it.text !in BUILT_IN && (it.reference as PsiPolyVariantReference).multiResolve(false).isEmpty() }.map { it.text }
            assertEmpty("In $name", lost)
        }
    }

    /**
     * The page colors a proof by `website/proofs/colors`, which this test writes: `./gradlew test --tests '*GiftsTest*' -PgiftProofs=../ratchet-ide/website/proofs -PupdateGifts`. So the page can't show other colors than the plugin.
     * A theorem without such a file has no colors on the page yet.
     */
    fun testThePageHasTheColorsOfThePlugin() {
        for (name in names()) {
            val colors = File(PROOFS, "colors/$name.txt")
            val text = shown(name).joinToString("") { (color, text) -> "${color.removePrefix("ANTT_").ifEmpty { "-" }} ${text.replace("\n", "\\n").replace(" ", "\\s")}\n" }
            if (System.getProperty("update.gifts") != null) {
                colors.parentFile.mkdirs()
                colors.writeText(text)
            } else if (colors.isFile) assertEquals("The colors of $name changed. Run this test with -PupdateGifts", colors.readText().replace("\r\n", "\n"), text)
        }
    }

    private companion object {
        val PROOFS = File(System.getProperty("gift.proofs") ?: "no-proofs")
        val OURS = setOf("NextYear", "NobodyIsLost", "RightWayUp", "WhoWritesFirst", "YouAreYou")

        /** From AnTT's prelude, which has no source file, and the names of libraries. */
        val BUILT_IN = setOf("Dec", "yes", "no", "std")

        /** Only names, in the files where AnTT's library declares them. The types here mean nothing. */
        val STAND_IN = mapOf(
            "antt-project.json" to """{"name": "std"}""",
            "src/Nat.antt" to "infix 50 ◌≤◌ ◌<◌\npub data ℕ : Type 0 where\n  zero : ℕ\n  suc : ℕ → ℕ\n\npub ◌+◌ : ℕ\npub data ◌≤◌ : ℕ → ℕ → Type 0 where\n  zero-le : ℕ\n\npub ◌<◌ : ℕ\npub add_comm : ℕ\npub dec_le : ℕ\npub le_refl : ℕ\n",
            "src/Path.antt" to "infix 50 ◌≡◌\ninfixr 60 ◌∙◌\npub ◌≡◌ : A\npub refl : A\npub ◌∙◌ : A\npub ap : A\n",
            "src/Logic.antt" to "pub ite : A\n",
            "src/List.antt" to "mod Defs\nmod Permutation\npub from std.List.Defs use List, [], ◌∷◌, ◌++◌\npub use std.List.Defs.Perm\npub from std.List.Permutation use Perm\n",
            "src/List/Defs.antt" to "pub mod Perm\ninfixr 67 ◌∷◌\npub data List (A : Type 0) : Type 0 where\n  [] : List A\n  ◌∷◌ : A → List A → List A\n\ninfixl 65 ◌++◌\npub ◌++◌ : A\n",
            "src/List/Defs/Perm.antt" to "pub from std.List.Permutation use cons, refl, swap, trans\n",
            "src/List/Permutation.antt" to "pub Perm : A\npub refl : A\npub cons : A\npub swap : A\npub trans : A\n",
        )
    }
}
