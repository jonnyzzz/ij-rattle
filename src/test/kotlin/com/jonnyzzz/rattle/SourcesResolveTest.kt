package com.jonnyzzz.rattle

import com.intellij.openapi.application.runWriteAction
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiPolyVariantReference
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.psi.Members
import com.jonnyzzz.rattle.psi.ReferenceElement
import com.jonnyzzz.rattle.psi.Types
import com.jonnyzzz.rattle.psi.back
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isSymbolicLink
import kotlin.io.path.name
import kotlin.io.path.readBytes

/** Opens each file of Rattle's `tests` folder next to its libraries. It needs all of Rattle, so the build has to be told where that is. */
class SourcesResolveTest : BasePlatformTestCase() {
    private val root: Path? = System.getProperty("rattle.sources")?.let { Path.of(it) }

    override fun shouldRunTest(): Boolean = root != null && super.shouldRunTest()

    fun testRattlesTests() {
        val top = myFixture.tempDirFixture.findOrCreateDir("rattle-sources")
        runWriteAction { for (folder in FOLDERS) copy(root!!.resolve(folder), VfsUtil.createDirectoryIfMissing(top, folder)) }
        IndexingTestUtil.waitUntilIndexesAreReady(project)

        val names = mutableMapOf<String, Int>()
        val resolved = mutableMapOf<String, Int>()
        val broken = sortedSetOf<String>()
        // How often completion knows what may stand behind a `.` or a `::`, and how often the name in the code is among that
        val offered = mutableMapOf<String, Int>()
        val right = mutableMapOf<String, Int>()
        fun complete(name: ReferenceElement) {
            val sign = back(name)?.text?.takeIf { it == "." || it == "::" } ?: return
            if (PsiTreeUtil.findFirstParent(name) { it.elementType === RattleElements.CLAUSE || it.elementType === RattleElements.GHOST } != null) return
            val found = if (sign == "::") Members.behind(name) else Types.of(back(back(name)))?.let { Members.ofValue(it, name) }.orEmpty()
            if (found.isEmpty()) return
            offered.merge(sign, 1, Int::plus)
            if (found.any { it.name == name.text.removePrefix("r#") }) right.merge(sign, 1, Int::plus)
        }
        var count = 0
        fun visit(file: VirtualFile) {
            if (file.isDirectory) return file.children.forEach(::visit)
            val extension = file.extension?.takeIf { it == "rt" || it == "antt" } ?: return
            val path = VfsUtil.getRelativePath(file, top)!!
            val psi = PsiManager.getInstance(project).findFile(file)!!
            count++
            if (PsiTreeUtil.findChildOfType(psi, PsiErrorElement::class.java) != null) broken.add(path)
            // Those are tests of errors, and some are of names that don't exist
            if (path.startsWith("rattle/tests/errors/")) return
            for (name in PsiTreeUtil.findChildrenOfType(psi, ReferenceElement::class.java)) {
                if (name.text in UNDECLARED) continue
                names.merge(extension, 1, Int::plus)
                if (extension == "rt" && count % 5 == 0) complete(name)
                if ((name.reference as PsiPolyVariantReference).multiResolve(false).isNotEmpty()) resolved.merge(extension, 1, Int::plus)
            }
        }
        visit(top.findFileByRelativePath("rattle/tests")!!)

        println("Checked $count files of Rattle's tests, ${broken.size} with syntax errors: ${broken.joinToString()}")
        val shares = names.keys.associateWith { 100.0 * (resolved[it] ?: 0) / names.getValue(it) }
        for ((extension, share) in shares) println("Checked ${names[extension]} names in .$extension files of Rattle's tests, %.1f%% lead to a declaration".format(share))
        for ((sign, all) in offered) {
            val share = 100.0 * (right[sign] ?: 0) / all
            println("Checked $all lists of what may follow a $sign in Rattle's tests, %.1f%% have the name that does".format(share))
            assertTrue("$sign: $share% of $all", all > 200 && share >= 88)
        }
        assertEquals(setOf(".", "::"), offered.keys)
        assertTrue("$count files", count > 1500)
        assertEmpty(broken - SYNTAX_ERRORS)
        for ((extension, least) in LEAST) assertTrue("$extension: ${shares[extension]}%", (shares[extension] ?: 0.0) >= least)
    }

    /** `library/third_party` has only what `library` has links to. */
    private fun copy(from: Path, to: VirtualFile) {
        for (file in Files.list(from).use { it.sorted().toList() }) {
            if (file.isDirectory()) {
                if (!file.isSymbolicLink() && !(file.name == "third_party" && from.name == "library")) copy(file, to.createChildDirectory(this, file.name))
            } else if (file.extension in setOf("rt", "antt") || file.name in setOf("BUILD.bazel", "antt-project.json")) {
                to.createChildData(this, file.name).setBinaryContent(file.readBytes())
            }
        }
    }

    private companion object {
        val FOLDERS = listOf("rattle/library", "rattle/tests", "rattle/logic", "antt/lib", "antt/crates/antt-native/modules")

        /** Rattle's own tests of syntax errors. */
        val SYNTAX_ERRORS = setOf("rattle/tests/errors/syntax.rt", "rattle/tests/errors/tests/unread_text.rt")

        /** The least share of names that has to resolve, in percent. The others are mostly of generated code, or need types to be inferred. */
        val LEAST = mapOf("rt" to 94.0, "antt" to 86.0)

        /** What the languages have built in, with no declaration to lead to. */
        val UNDECLARED = (
            "u8 u16 u32 u64 u128 usize i8 i16 i32 i64 i128 isize f32 f64 bool char str " +
                "derive Rust C repr inline keyed_by uses rust_name no_mangle macro_export thread_local offset_of " +
                "ident expr ty stmt pat block item literal lifetime vis path meta " +
                "result io self Self this-call this-clauses old new now requires ensures types logic contracts " +
                "Rattle Prim Native tt Unit ⊥ omega grind grind_qf cc rw ← only absurd"
            ).split(" ").toSet()
    }
}
