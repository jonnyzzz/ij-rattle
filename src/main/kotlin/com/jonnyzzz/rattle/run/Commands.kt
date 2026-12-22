package com.jonnyzzz.rattle.run

import com.intellij.openapi.fileEditor.impl.LoadTextUtil
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.intellij.util.execution.ParametersListUtil
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleFile
import com.jonnyzzz.rattle.psi.Crate
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.SourceFile

/** What checks or runs a place in the code. */
class Command(val title: String, val line: String, val folder: VirtualFile)

object Commands {
    /** For the name of a function, or for the start of a file in AnTT. */
    fun at(leaf: PsiElement): Command? {
        val file = leaf.containingFile as? SourceFile ?: return null
        if (file !is RattleFile) return if (leaf == start(file)) forAntt(file) else null
        val function = leaf.parent as? NamedElement ?: return null
        if (function.elementType !== RattleElements.FUNCTION || function.nameIdentifier != leaf) return null
        return forFunction(function)
    }

    private fun start(file: SourceFile): PsiElement? {
        var leaf: PsiElement? = PsiTreeUtil.getDeepestFirst(file)
        while (leaf is PsiWhiteSpace || leaf is PsiComment || leaf != null && leaf.textLength == 0) leaf = PsiTreeUtil.nextLeaf(leaf)
        return leaf
    }

    private fun forFunction(function: NamedElement): Command? {
        val crate = Crate.of(function) ?: return null
        val bazel = Package.of(crate) ?: return null
        val name = function.name ?: return null
        val isTest = function.children.any { it.elementType === RattleElements.ATTRIBUTE && it.text.filterNot(Char::isWhitespace) == "#[test]" }
        return when {
            isTest -> bazel.test()?.let { Command("Test $it", "bazel test ${bazel.label(it)}", bazel.root) }
            name == "main" && function.parent is RattleFile -> bazel.only("rattle_binary")?.let { Command("Run $it", "bazel run ${bazel.label(it)}", bazel.root) }
            function.children.any { it.elementType === RattleElements.CLAUSE } -> {
                val target = bazel.crate() ?: return null
                val prefix = Crate.generatedName(function) ?: return null
                Command("Check $prefix", "bazel run ${bazel.label(target)}.dev -- --only " + ParametersListUtil.join(prefix), bazel.root)
            }
            else -> null
        }
    }

    private fun forAntt(file: SourceFile): Command? {
        val source = file.originalFile.virtualFile ?: return null
        for (folder in generateSequence(source.parent) { it.parent }) {
            if (folder.findChild("antt-project.json") != null) {
                val path = VfsUtilCore.getRelativePath(source, folder) ?: return null
                // A check of `Lib.antt` alone would leave out the modules below it
                return if (path == "src/Lib.antt") Command("Check ${folder.name}", "antt check src", folder)
                else Command("Check ${source.name}", "antt check --allow-holes " + ParametersListUtil.join(path), folder)
            }
            if (folder.findChild("BUILD.bazel") != null) break
        }
        val bazel = Crate.of(file)?.let(Package::of) ?: return null
        return bazel.crate()?.let { Command("Check $it", "bazel run ${bazel.label(it)}.dev", bazel.root) }
    }

    /** The rules of a `BUILD.bazel`, by their text. */
    private class Package(val root: VirtualFile, private val path: String, private val rules: List<Rule>) {
        class Rule(val kind: String, val name: String, val crate: String?)

        fun label(name: String) = "//$path:$name"

        /** The only rule of that kind: which of several is meant isn't known here. */
        fun only(kind: String): String? = rules.filter { it.kind == kind }.singleOrNull()?.name

        /** The library, or else the program. */
        fun crate(): String? = if (rules.any { it.kind == "rattle_library" }) only("rattle_library") else only("rattle_binary")
        fun test(): String? = rules.filter { it.kind == "rattle_test" && (it.crate == null || it.crate.removePrefix(":") == crate()) }.singleOrNull()?.name

        companion object {
            fun of(crate: Crate): Package? {
                val build = crate.folder.findChild("BUILD.bazel") ?: return null
                val file = PsiManager.getInstance(crate.project).findFile(build) ?: return null
                val root = generateSequence(crate.folder) { it.parent }.firstOrNull { folder -> ROOTS.any { folder.findChild(it) != null } } ?: return null
                val rules = CachedValuesManager.getCachedValue(file) { CachedValueProvider.Result.create(read(LoadTextUtil.loadText(build)), file) }
                return Package(root, VfsUtilCore.getRelativePath(crate.folder, root).orEmpty(), rules)
            }

            private fun read(text: CharSequence): List<Rule> {
                val code = text.lines().joinToString("\n") { it.substringBefore('#') }
                return RULE.findAll(code).mapNotNull { rule ->
                    var depth = 0
                    val arguments = code.substring(rule.range.last).takeWhile { if (it == '(') depth++ else if (it == ')') depth--; depth > 0 }
                    fun argument(name: String) = Regex("\\b$name\\s*=\\s*\"([^\"]+)\"").find(arguments)?.groupValues?.get(1)
                    argument("name")?.let { Rule(rule.groupValues[1], it, argument("crate")) }
                }.toList()
            }

            private val RULE = Regex("(?m)^(rattle_library|rattle_binary|rattle_test)\\s*\\(")
            private val ROOTS = listOf("MODULE.bazel", "WORKSPACE.bazel", "WORKSPACE", "REPO.bazel")
        }
    }
}
