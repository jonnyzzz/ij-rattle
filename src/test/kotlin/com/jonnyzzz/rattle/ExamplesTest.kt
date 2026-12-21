package com.jonnyzzz.rattle

import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.lang.LanguageStructureViewBuilder
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jonnyzzz.rattle.features.SourceDocumentation
import com.jonnyzzz.rattle.psi.Crate
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.ReferenceElement
import com.jonnyzzz.rattle.psi.SourceFile

/** Opens Rattle's own examples, which are in `src/test/testData/rattle`. */
class ExamplesTest : BasePlatformTestCase() {
    override fun getTestDataPath(): String = "src/test/testData"

    override fun setUp() {
        super.setUp()
        myFixture.copyDirectoryToProject("rattle/rattle/examples", "examples")
    }

    private fun file(path: String): PsiFile = PsiManager.getInstance(project).findFile(myFixture.findFileInTempDir("examples/$path"))!!

    private fun sources(): List<PsiFile> = buildList {
        fun visit(folder: com.intellij.openapi.vfs.VirtualFile) {
            for (child in folder.children) if (child.isDirectory) visit(child)
            else PsiManager.getInstance(project).findFile(child)?.takeIf { it is SourceFile }?.let(::add)
        }
        visit(myFixture.findFileInTempDir("examples"))
    }

    /** What the text at the `|` in [place] leads to, as `file: name`. */
    private fun target(path: String, place: String): List<String> {
        val file = file(path)
        val start = file.text.indexOf(place.replace("|", ""))
        assertTrue("No '$place' in $path", start >= 0)
        val leaf = file.findElementAt(start + place.indexOf('|'))!!
        val reference = PsiTreeUtil.findFirstParent(leaf) { it.reference != null }?.reference ?: return listOf("no reference")
        val targets = (reference as com.intellij.psi.PsiPolyVariantReference).multiResolve(false).mapNotNull { it.element }
        return targets.map { it.containingFile.virtualFile.path.substringAfter("examples/") + ((it as? NamedElement)?.let { ": ${it.name}" } ?: "") }
    }

    fun testSourcesHaveNoErrors() {
        val files = sources()
        assertEquals(102, files.size)
        assertEmpty(files.flatMap { file ->
            PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).map { "${file.virtualFile.path}: ${it.errorDescription} at '${it.parent.text.take(60)}'" }
        })
    }

    /** Each signature that a reader sees by its layout is one for the parser too. */
    fun testEachDeclarationIsFound() {
        for (file in sources()) {
            val found = PsiTreeUtil.findChildrenOfType(file, NamedElement::class.java).filter { !it.kind.isLocal }.map { it.name }
            val pattern = if (file is RattleFile) Regex("""(?m)^\s*(?:pub(?:\([^)]*\))? )?(?:const |unsafe )*(?:fn|struct|enum|trait|mod) (\w+)""")
            else Regex("""(?m)^ *(?:pub |abbrev |unfoldable )*([^\s(){}\[\].,;:"|=λ→]+)(?: \{[^}]*\})? : """)
            val missing = pattern.findAll(file.text.replace(Regex("(?m)^\\s*(--|//).*"), "")).map { it.groupValues[1] }.filter { it !in found }.toList()
            assertEmpty("In ${file.virtualFile.path}", missing)
        }
    }

    fun testRattleReferences() {
        assertEquals(listOf("exprc/src/evaluate.rt: visit"), target("exprc/src/evaluate.rt", "=> |visit(&mut tasks"))
        assertEquals(listOf("exprc/src/evaluate.rt: Visit"), target("exprc/src/evaluate.rt", "Task::|Visit(expr)"))
        assertEquals(listOf("exprc/src/evaluate.rt: tasks"), target("exprc/src/evaluate.rt", "    |tasks.destroy_empty()"))
        assertEquals(listOf("exprc/src/evaluate.rt: task"), target("exprc/src/evaluate.rt", "match |task {"))
        assertEquals(listOf("exprc/src/evaluate.rt: part"), target("exprc/src/evaluate.rt", "visit(&mut tasks, |part)"))
        assertEquals(listOf("exprc/src/assembler.rt: encode"), target("exprc/src/evaluate.rt", "=> |encode(&mut code"))
        assertEquals(listOf("exprc/src/expr.rt: Expr"), target("exprc/src/evaluate.rt", "evaluate(expr: |Expr)"))
        assertEquals(listOf("exprc/src/expr.rt: Neg"), target("exprc/src/evaluate.rt", "UnOp::|Neg =>"))
    }

    fun testReferencesInClauses() {
        assertEquals(listOf("exprc/specs/Machine.antt: Computes"), target("exprc/src/evaluate.rt", "{ |Computes result"))
        assertEquals(listOf("exprc/src/evaluate.rt: expr"), target("exprc/src/evaluate.rt", "(twin.eval |expr)"))
        assertEquals(listOf("exprc/specs/Twins.antt: eval"), target("exprc/src/evaluate.rt", "(twin.|eval expr)"))
        assertEquals(listOf("exprc/specs/Twins.antt"), target("exprc/src/evaluate.rt", "(|twin.eval expr)"))
        assertEquals(listOf("exprc/src/evaluate.rt: code"), target("exprc/src/evaluate.rt", "DoesAll |code tasks.new"))
    }

    fun testAnttReferences() {
        val lists = "exprc/proofs/Lists.antt"
        assertEquals(listOf("$lists: last_of"), target(lists, "(first ∷◌) (|last_of next rest"))
        assertEquals(listOf("$lists: rest"), target(lists, "last_of next |rest x is)"))
        assertEquals(listOf("exprc/specs/Process.antt: as_bytes"), target(lists, "append : (a b : List ℕ) → |as_bytes"))
        assertEquals(listOf("$lists: popped"), target("exprc/proofs/Evaluate.antt", "Lists use |popped"))
    }

    fun testVariablesOfChunks() {
        val code = "chunks/src/lib.rt"
        assertEquals(listOf("$code: middle"), target(code, "first |middle size front.old"))
        assertEquals(listOf("$code: front"), target(code, "first middle size |front.old"))
        assertEquals(listOf("$code: row"), target(code, "{ |row.new ≡"))
        assertEquals(listOf("$code: y"), target(code, "row.fill(|y)"))
        assertEquals(listOf("$code: F"), target(code, "(|F-Fn.pre work.now) 0"))

        val proofs = "chunks/proofs/Lib.antt"
        assertEquals(listOf("$proofs: Q"), target(proofs, "(one_done |Q it"))
        assertEquals(listOf("$proofs: P"), target(proofs, "MayStart |P first z.0"))
        assertEquals(listOf("$proofs: 𝓁"), target(proofs, "needs {|𝓁}"))
        // What a goal's argument has comes from the function that the goal is about
        assertEquals(listOf("$code: size"), target(proofs, "let size = it.args.|size"))
        assertEquals(listOf("$code: half"), target(proofs, "let half = it.|half.result"))
        assertEquals(listOf("$code: half"), target(proofs, "omega only it.|if-half-eq0.is"))
        assertEquals(listOf("$code: T"), target(proofs, "MutValue (List g.|T.Value)"))
    }

    fun testVariableColors() {
        fun colors(path: String): Map<String, Set<String>> {
            myFixture.openFileInEditor(file(path).virtualFile)
            val infos = myFixture.doHighlighting().filter { it.forcedTextAttributesKey != null }
            return infos.groupBy({ it.text }, { it.forcedTextAttributesKey.externalName }).mapValues { it.value.toSet() }
        }
        val code = colors("chunks/src/lib.rt")
        assertEquals(setOf("RATTLE_VARIABLE"), code["middle"])
        assertEquals(setOf("RATTLE_PARAMETER"), code["items"])
        assertEquals(setOf("RATTLE_PARAMETER"), code["row"])
        assertEquals(setOf("RATTLE_TYPE_PARAMETER"), code["T"])
        assertEquals(setOf("RATTLE_PRIMITIVE_TYPE"), code["usize"])
        assertEquals(setOf("RATTLE_FUNCTION_CALL"), code["split_at_mut"])
        // A variable of a clause's own
        assertContainsElements(code["it"]!!, "ANTT_VARIABLE")

        val proofs = colors("chunks/proofs/Halves.antt")
        assertEquals(setOf("ANTT_VARIABLE"), proofs["items"])
        assertEquals(setOf("ANTT_VARIABLE"), proofs["P"])
        assertEquals(setOf("ANTT_TACTIC"), proofs["omega"])
        assertEquals(setOf("ANTT_DECLARATION"), proofs["in_front"])
    }

    fun testProofsLeadToCode() {
        assertEquals(listOf("exprc/src/evaluate.rt: unary"), target("exprc/proofs/Evaluate.antt", "needs.|evaluate-unary-returns-goal"))
        assertEquals(listOf("exprc/src/expr.rt: Expr"), target("exprc/proofs/Evaluate.antt", "|expr-Expr as Expr"))

        val crate = Crate.of(file("exprc/src/expr.rt"))!!
        val eval = crate.codeFor("expr-impl-UnOp-eval-returns")!!
        assertEquals("UnOp", eval.container)
        assertEquals(listOf("expr-impl-UnOp-eval-returns"), crate.proofsOf(eval).map { it.name })
    }

    /** Each goal that the proofs name is about code that the crate has. */
    fun testEachGoalHasCode() {
        val goal = Regex("""needs\.([\w-]+)-goal""")
        for (crate in listOf("exprc", "chunks", "rounding")) {
            val code = Crate.of(file("$crate/src/lib.rt"))!!
            val names = sources().filter { "/$crate/proofs/" in it.virtualFile.path }.flatMap { goal.findAll(it.text).map { it.groupValues[1] } }
            assertTrue(names.isNotEmpty())
            assertEmpty(names.filter { code.codeFor(it) == null })
        }
    }

    fun testLineMarkers() {
        for ((path, tooltip) in listOf(
            "exprc/src/evaluate.rt" to "Go to the proofs of 'unary'",
            "exprc/proofs/Evaluate.antt" to "Go to 'unary', which this is about",
        )) {
            myFixture.openFileInEditor(file(path).virtualFile)
            myFixture.doHighlighting()
            val markers: List<LineMarkerInfo<*>> = DaemonCodeAnalyzerImpl.getLineMarkers(myFixture.editor.document, project)
            assertContainsElements(markers.map { it.lineMarkerTooltip }, tooltip)
        }
    }

    private fun usages(path: String, name: String): Map<String, Int> {
        val element = PsiTreeUtil.findChildrenOfType(file(path), NamedElement::class.java).first { it.name == name && !it.kind.isLocal }
        return ReferencesSearch.search(element).findAll().groupingBy { it.element.containingFile.virtualFile.path.substringAfter("examples/") }.eachCount()
    }

    fun testUsages() {
        assertEquals(1, usages("exprc/src/evaluate.rt", "unary")["exprc/src/evaluate.rt"])
        assertContainsElements(usages("exprc/specs/Machine.antt", "Computes").keys, "exprc/src/evaluate.rt")
        assertContainsElements(usages("exprc/proofs/Lists.antt", "popped").keys, "exprc/proofs/Evaluate.antt")
    }

    fun testStructure() {
        fun show(tree: TreeElement, depth: Int = 0): String =
            "  ".repeat(depth) + tree.presentation.presentableText + "\n" + tree.children.joinToString("") { show(it, depth + 1) }

        fun structure(path: String): String {
            val file = file(path)
            val model = (LanguageStructureViewBuilder.getInstance().getStructureViewBuilder(file) as TreeBasedStructureViewBuilder).createStructureViewModel(null)
            return try { show(model.root) } finally { com.intellij.openapi.util.Disposer.dispose(model) }
        }
        assertEquals("evaluate.rt\n  evaluate\n  Task\n    Visit\n    Emit\n  visit\n  unary\n  binary\n", structure("exprc/src/evaluate.rt"))
        assertTrue(structure("exprc/src/expr.rt").contains("  impl UnOp\n    eval\n"))
        assertTrue(structure("exprc/proofs/Lists.antt").startsWith("Lists.antt\n  last_of\n  has_last\n  popped\n"))
    }

    fun testDocumentation() {
        val unary = PsiTreeUtil.findChildrenOfType(file("exprc/src/evaluate.rt"), NamedElement::class.java).first { it.name == "visit" }
        assertTrue(SourceDocumentation.signature(unary).startsWith("fn visit(tasks: &mut Vec<Task>, expr: Expr)\n    ensures suffices {"))
        assertFalse("match" in SourceDocumentation.signature(unary))
        assertTrue(SourceDocumentation.comment(unary).startsWith("The last task runs first."))
        assertTrue(SourceDocumentation().generateDoc(unary, null)!!.contains("evaluate.rt"))
    }

    private companion object {
        val BUILT_IN = setOf("u8", "u16", "u32", "u64", "usize", "i8", "i32", "i64", "f32", "f64", "bool", "str", "char", "result", "self", "now", "old", "new")
    }

    /** How many names of each kind of file have a target, so that a change for the worse shows. */
    fun testMostNamesResolve() {
        for ((extension, least) in listOf("rt" to 60, "antt" to 60)) {
            val names = sources().filter { it.virtualFile.extension == extension }.flatMap { PsiTreeUtil.findChildrenOfType(it, ReferenceElement::class.java) }
                .filter { it.text !in BUILT_IN && PsiTreeUtil.findFirstParent(it) { it.elementType === RattleElements.ATTRIBUTE } == null }
            val found = names.filter { (it.reference as com.intellij.psi.PsiPolyVariantReference).multiResolve(false).isNotEmpty() }
            val percent = 100 * found.size / names.size
            println("RESOLVED .$extension: ${found.size} of ${names.size}, $percent%")
            val missing = (names - found.toSet()).groupingBy { it.text }.eachCount().entries.sortedByDescending { it.value }.take(40)
            println("UNRESOLVED .$extension: ${missing.joinToString { "${it.key} ${it.value}" }}")
            assertTrue("$percent% of names in .$extension files", percent >= least)
        }
    }
}
