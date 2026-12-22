// Adapted from RattleRenameProcessor in https://github.com/ptmt/rattle-intellij-plugin
// Copyright (c) 2026 Dima Loktev, under the MIT License: see NOTICE.md
package com.jonnyzzz.rattle.features

import com.intellij.psi.PsiDirectory
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFileSystemItem
import com.intellij.psi.util.elementType
import com.intellij.refactoring.rename.RenamePsiElementProcessor
import com.intellij.refactoring.rename.RenamePsiFileProcessor
import com.intellij.util.containers.MultiMap
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleFile
import com.jonnyzzz.rattle.psi.Modules
import com.jonnyzzz.rattle.psi.NamedElement

private const val ENDING = ".rt"

/** The folder `a` next to `a.rt`, which has the submodules of `a`. */
private fun folder(file: RattleFile): PsiDirectory? = file.containingDirectory?.findSubdirectory(file.name.removeSuffix(ENDING))

/** The platform asks only the processor of what the user renames, so each looks at all that is renamed with it. */
private fun findOverwritten(conflicts: MultiMap<PsiElement, String>, renames: Map<PsiElement, String>) {
    for ((own, name) in renames) {
        val parent = (own as? PsiFileSystemItem)?.parent as? PsiDirectory ?: continue
        val other = (if (own is PsiDirectory) parent.findSubdirectory(name) else parent.findFile(name)) ?: continue
        // A disk that ignores case finds the same file under the new name
        if (other != own) conflicts.putValue(other, "$name is already in ${parent.name}")
    }
}

/** Renames `a.rt`, and the folder of its submodules, together with `mod a;`. */
class RenameModule : RenamePsiElementProcessor() {
    override fun canProcessElement(element: PsiElement): Boolean = element is NamedElement && element.elementType === RattleElements.MODULE

    override fun prepareRenaming(element: PsiElement, newName: String, allRenames: MutableMap<PsiElement, String>) {
        if (Modules.isInBraces(element)) return
        val file = Modules.file(element) ?: return
        val name = newName.removePrefix("r#")
        allRenames[file] = name + ENDING
        folder(file)?.let { allRenames[it] = name }
    }

    override fun findExistingNameConflicts(element: PsiElement, newName: String, conflicts: MultiMap<PsiElement, String>, allRenames: Map<PsiElement, String>) =
        findOverwritten(conflicts, allRenames)
}

/** Renames `mod a;`, and the folder of its submodules, together with `a.rt`. */
class RenameModuleFile : RenamePsiFileProcessor() {
    override fun canProcessElement(element: PsiElement): Boolean = element is RattleFile

    override fun prepareRenaming(element: PsiElement, newName: String, allRenames: MutableMap<PsiElement, String>) {
        val name = newName.removeSuffix(ENDING)
        if (name == newName || !RattleNamesValidator().isIdentifier(name, element.project)) return
        val module = Modules.declaration(element as RattleFile) ?: return
        allRenames[module] = name
        folder(element)?.let { allRenames[it] = name }
    }

    override fun findExistingNameConflicts(element: PsiElement, newName: String, conflicts: MultiMap<PsiElement, String>, allRenames: Map<PsiElement, String>) =
        findOverwritten(conflicts, allRenames)
}
