package com.jonnyzzz.rattle.psi

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.GlobalSearchScopes
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements

/** A crate's folder, which holds its code in `src`, and AnTT in `specs`, `proofs` and `lemmas`. */
class Crate(val folder: VirtualFile, private val manager: PsiManager) {

    val project: Project get() = manager.project
    val scope: GlobalSearchScope get() = GlobalSearchScopes.directoryScope(project, folder, true)

    private class Names(val code: Map<String, NamedElement>, val proofs: List<NamedElement>)

    private val names: Names
        get() = CachedValuesManager.getCachedValue(manager.findDirectory(folder)!!) {
            val crate = Crate(folder, manager)
            val code = buildMap {
                for (file in crate.sources("src", "rt")) for (it in crate.declarations(file)) put(generatedName(it) ?: continue, it)
            }
            val proofs = crate.sources("proofs", "antt").flatMap(crate::declarations)
            CachedValueProvider.Result.create(Names(code, proofs), PsiModificationTracker.MODIFICATION_COUNT)
        }

    /** The code that a name such as `expr-impl-UnOp-eval-returns` is about. */
    fun codeFor(name: String): NamedElement? {
        val names = names.code
        var prefix = name
        while (true) {
            names[prefix]?.let { return it }
            val end = prefix.lastIndexOf('-')
            if (end < 0) return null
            prefix = prefix.substring(0, end)
        }
    }

    fun proofsOf(code: NamedElement): List<NamedElement> {
        val name = generatedName(code) ?: return emptyList()
        return names.proofs.filter { it.name!!.startsWith(name) && codeFor(it.name!!) == code }
    }

    fun file(path: String): SourceFile? = folder.findFileByRelativePath(path)?.let { manager.findFile(it) as? SourceFile }

    private fun sources(root: String, extension: String): List<SourceFile> {
        val folder = folder.findChild(root) ?: return emptyList()
        val files = mutableListOf<VirtualFile>()
        VfsUtilCore.iterateChildrenRecursively(folder, null) { file ->
            if (!file.isDirectory && file.extension == extension) files.add(file)
            true
        }
        return files.mapNotNull { manager.findFile(it) as? SourceFile }
    }

    private fun declarations(file: SourceFile) =
        PsiTreeUtil.findChildrenOfType(file, NamedElement::class.java).filter { !it.kind.isLocal && it.name != null }

    companion object {
        fun of(element: PsiElement): Crate? {
            var folder = element.containingFile?.originalFile?.virtualFile?.parent
            while (folder != null) {
                if (folder.findChild("src") != null && (folder.findChild("BUILD.bazel") != null || folder.findChild("specs") != null
                        || folder.findChild("proofs") != null)
                ) return Crate(folder, element.manager)
                folder = folder.parent
            }
            return null
        }

        /** `expr-impl-UnOp-eval` for the `eval` of `impl UnOp` in `src/expr.rt`. */
        fun generatedName(code: NamedElement): String? {
            val name = code.name ?: return null
            val parts = mutableListOf(name)
            var parent = code.parent
            while (parent != null && parent !is SourceFile) {
                if (parent.elementType === RattleElements.IMPL) {
                    val type = implementedType(parent) ?: return null
                    val trait = implementedTrait(parent)
                    parts.add(0, if (trait == null) "impl-$type" else "impl-$trait-for-$type")
                } else if (parent is NamedElement) {
                    parts.add(0, parent.name ?: return null)
                }
                parent = parent.parent
            }
            var file = code.containingFile?.originalFile?.virtualFile ?: return null
            if (file.nameWithoutExtension != "lib" && file.nameWithoutExtension != "main") parts.add(0, file.nameWithoutExtension)
            while (true) {
                file = file.parent ?: return null
                if (file.name == "src") break
                parts.add(0, file.name)
            }
            return parts.joinToString("-")
        }
    }
}
