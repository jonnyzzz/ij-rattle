package com.jonnyzzz.rattle.psi

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.GlobalSearchScopes
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements

/** A crate's folder, which holds its code in `src`, and AnTT in `specs`, `proofs` and `lemmas`. */
class Crate(val folder: VirtualFile, val manager: PsiManager) {

    val project: Project get() = manager.project
    val scope: GlobalSearchScope get() = GlobalSearchScopes.directoryScope(project, folder, true)

    /** Its own folder, and those that it has links into: `third_party/rust/std` next to `std`. */
    val folders: List<VirtualFile> by lazy {
        val others = folder.parent?.findChild(THIRD_PARTY)?.children.orEmpty().mapNotNull { it.findChild(folder.name) }
        listOf(folder) + others.filter { it.isDirectory && it.findChild("BUILD.bazel") == null }
    }

    private class Names(val code: Map<String, Place>, val proofs: List<Pair<String, Place>>)

    private val names: Names
        get() = CachedValuesManager.getCachedValue(manager.findDirectory(folder)!!) {
            val project = manager.project
            val crate = Crate(folder, manager)
            val code = buildMap {
                for (file in crate.files("src", "rt")) {
                    val prefix = filePrefix(file) ?: continue
                    for (declaration in DeclarationIndex.declarations(file, project).values.flatten()) {
                        if (declaration.path.isNotEmpty()) put(prefix + declaration.path, Place(file, declaration))
                    }
                }
            }
            val proofs = crate.files("proofs", "antt").flatMap { file ->
                DeclarationIndex.declarations(file, project).flatMap { (name, found) -> found.map { name to Place(file, it) } }
            }
            CachedValueProvider.Result.create(Names(code, proofs), DeclarationIndex.tracker(project), VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS)
        }

    /** What the `impl`s and traits of the crate have, by the name of the type or the trait. */
    val members: Map<String, List<Place>>
        get() = CachedValuesManager.getCachedValue(manager.findDirectory(folder)!!) {
            val project = manager.project
            val crate = Crate(folder, manager)
            val members = crate.folders.flatMap { crate.files("src", "rt", it) }.flatMap { file ->
                DeclarationIndex.declarations(file, project).values.flatten().filter { it.container != null }.map { it.container!! to Place(file, it) }
            }.groupBy({ it.first }, { it.second })
            CachedValueProvider.Result.create(members, DeclarationIndex.tracker(project), VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS)
        }

    private fun placeFor(name: String): Place? {
        val names = names.code
        var prefix = name
        while (true) {
            names[prefix]?.let { return it }
            val end = prefix.lastIndexOf('-')
            if (end < 0) return null
            prefix = prefix.substring(0, end)
        }
    }

    /** The code that a name such as `expr-impl-UnOp-eval-returns` is about. */
    fun codeFor(name: String): NamedElement? = placeFor(name)?.element(manager)

    fun proofsOf(code: NamedElement): List<NamedElement> {
        val name = generatedName(code) ?: return emptyList()
        val place = names.code[name] ?: return emptyList()
        return names.proofs.filter { (proof, _) -> proof.startsWith(name) && placeFor(proof) === place }.mapNotNull { it.second.element(manager) }
    }

    fun file(path: String): SourceFile? = folder.findFileByRelativePath(path)?.let { manager.findFile(it) as? SourceFile }

    private fun files(root: String, extension: String, folder: VirtualFile = this.folder): List<VirtualFile> {
        val files = mutableListOf<VirtualFile>()
        folder.findChild(root)?.let { root -> VfsUtilCore.iterateChildrenRecursively(root, null) { file ->
            if (!file.isDirectory && file.extension == extension) files.add(file)
            true
        } }
        return files
    }

    companion object {
        fun of(element: PsiElement): Crate? {
            var folder = element.containingFile?.originalFile?.virtualFile?.parent
            while (folder != null) {
                // A part of the crate in `third_party/rust/std` belongs to `std`
                val library = folder.parent?.parent?.takeIf { it.name == THIRD_PARTY }?.parent
                if (library != null && folder.findChild("BUILD.bazel") == null) {
                    library.findChild(folder.name)?.takeIf { it.findChild("BUILD.bazel") != null }?.let { return Crate(it, element.manager) }
                }
                if (folder.findChild("src") != null && (folder.findChild("BUILD.bazel") != null || folder.findChild("specs") != null
                        || folder.findChild("proofs") != null)
                ) return Crate(folder, element.manager)
                folder = folder.parent
            }
            return null
        }

        private const val THIRD_PARTY = "third_party"

        /** `expr-impl-UnOp-eval` for the `eval` of `impl UnOp` in `src/expr.rt`. */
        fun generatedName(code: NamedElement): String? {
            val file = code.containingFile?.originalFile?.virtualFile ?: return null
            return (filePrefix(file) ?: return null) + (pathInFile(code) ?: return null)
        }

        fun pathInFile(code: NamedElement): String? {
            val parts = mutableListOf(code.name ?: return null)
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
            return parts.joinToString("-")
        }

        /** `a-b-` for `src/a/b.rt`. */
        private fun filePrefix(source: VirtualFile): String? {
            val parts = mutableListOf<String>()
            var file = source
            if (file.nameWithoutExtension != "lib" && file.nameWithoutExtension != "main") parts.add(file.nameWithoutExtension)
            while (true) {
                file = file.parent ?: return null
                if (file.name == "src") break
                parts.add(0, file.name)
            }
            return parts.joinToString("") { "$it-" }
        }
    }
}
