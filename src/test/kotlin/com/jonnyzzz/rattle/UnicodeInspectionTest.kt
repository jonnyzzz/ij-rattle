package com.jonnyzzz.rattle

import com.intellij.codeInspection.NonAsciiCharactersInspection
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/** AnTT's names and operators are made of Greek letters and symbols, so the IDE must not warn of them there. */
class UnicodeInspectionTest : BasePlatformTestCase() {
    private fun warnings(file: String, text: String): List<String> {
        val inspection = NonAsciiCharactersInspection()
        // With all of its checks, also those that are off by default
        for (field in inspection.javaClass.fields) if (field.name.startsWith("CHECK_FOR_")) field.setBoolean(inspection, true)
        myFixture.enableInspections(inspection)
        myFixture.configureByText(file, text)
        return myFixture.doHighlighting().filter { it.inspectionToolId == "NonAsciiCharacters" }
            .map { "${it.text}: ${it.description}" }
    }

    fun testAnttFiles() {
        assertEquals(
            emptyList<String>(),
            warnings("Lib.antt", "-- Größe of αβγ-x\npub Σx : ℕ → Type\nΣx n = f₁ n × \"naïve\"\n\npub aβ : (λx : ℕ) → ℕ\naβ λx = λx\n"),
        )
    }

    fun testOtherFilesKeepTheWarning() {
        assertNotEmpty(warnings("notes.txt", "aβc and naïve"))
        assertNotEmpty(warnings("lib.rt", "// aβc\nfn f() {}\n"))
    }

    fun testClausesInRattleFiles() {
        assertEquals(emptyList<String>(), warnings("lib.rt", "fn f(x: u8) -> u8\nensures { twin.aβ-eval x ≡ Σx }\n{ x }\n"))
    }
}
