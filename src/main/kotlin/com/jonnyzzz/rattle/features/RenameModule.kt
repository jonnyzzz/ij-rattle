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
import com.jonnyzzz.rattle.antt.AnttElements
import com.jonnyzzz.rattle.psi.AnttScope
import com.jonnyzzz.rattle.psi.Modules
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.SourceFile

private fun fileOf(module: PsiElement): SourceFile? = when {
    module.elementType === RattleElements.MODULE -> if (Modules.isInBraces(module)) null else Modules.file(module)
    else -> AnttScope.moduleFile(module as NamedElement)
}

private fun namesOf(file: SourceFile): List<NamedElement> =
    if (file is RattleFile) listOfNotNull(Modules.declaration(file)) else AnttScope.moduleNames(file)

/** Adds the file, the folder next to it that has its submodules, and its names in code. */
private fun addAll(file: SourceFile, name: String, renames: MutableMap<PsiElement, String>) {
    val ending = "." + file.name.substringAfterLast('.')
    for (declaration in namesOf(file)) renames[declaration] = name
    renames[file] = name + ending
    file.containingDirectory?.findSubdirectory(file.name.removeSuffix(ending))?.let { renames[it] = name }
}

/** The platform asks only the processor of what the user renames, so each looks at all that is renamed with it. */
private fun findOverwritten(conflicts: MultiMap<PsiElement, String>, renames: Map<PsiElement, String>) {
    for ((own, name) in renames) {
        val parent = (own as? PsiFileSystemItem)?.parent as? PsiDirectory ?: continue
        val other = (if (own is PsiDirectory) parent.findSubdirectory(name) else parent.findFile(name)) ?: continue
        // A disk that ignores case finds the same file under the new name
        if (other != own) conflicts.putValue(other, "$name is already in ${parent.name}")
    }
}

/** Renames `a.rt` or `a.antt`, and the folder of its submodules, together with `mod a`. */
class RenameModule : RenamePsiElementProcessor() {
    override fun canProcessElement(element: PsiElement): Boolean = element is NamedElement
        && (element.elementType === RattleElements.MODULE || element.elementType === AnttElements.DECLARED_NAME && element.parent.elementType === AnttElements.MODULE)

    override fun prepareRenaming(element: PsiElement, newName: String, allRenames: MutableMap<PsiElement, String>) {
        addAll(fileOf(element) ?: return, newName.removePrefix("r#"), allRenames)
        allRenames[element] = newName
    }

    override fun findExistingNameConflicts(element: PsiElement, newName: String, conflicts: MultiMap<PsiElement, String>, allRenames: Map<PsiElement, String>) =
        findOverwritten(conflicts, allRenames)
}

/** Renames `mod a`, and the folder of its submodules, together with `a.rt` or `a.antt`. */
class RenameModuleFile : RenamePsiFileProcessor() {
    override fun canProcessElement(element: PsiElement): Boolean = element is SourceFile

    override fun prepareRenaming(element: PsiElement, newName: String, allRenames: MutableMap<PsiElement, String>) {
        val file = element as SourceFile
        val name = newName.substringBeforeLast('.')
        val names = if (file is RattleFile) RattleNamesValidator() else AnttNamesValidator()
        if (newName.substringAfterLast('.') != file.name.substringAfterLast('.') || !names.isIdentifier(name, file.project)) return
        // Without its `mod` line, a file is no module
        if (namesOf(file).isNotEmpty()) addAll(file, name, allRenames)
    }

    override fun findExistingNameConflicts(element: PsiElement, newName: String, conflicts: MultiMap<PsiElement, String>, allRenames: Map<PsiElement, String>) =
        findOverwritten(conflicts, allRenames)
}
