package com.jonnyzzz.rattle.features

import com.intellij.lang.refactoring.RefactoringSupportProvider
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.psi.util.elementType
import com.intellij.refactoring.RefactoringActionHandler
import com.intellij.refactoring.safeDelete.NonCodeUsageSearchInfo
import com.intellij.refactoring.safeDelete.SafeDeleteProcessor
import com.intellij.refactoring.safeDelete.SafeDeleteProcessorDelegateBase
import com.intellij.refactoring.safeDelete.usageInfo.SafeDeleteReferenceSimpleDeleteUsageInfo
import com.intellij.usageView.UsageInfo
import com.intellij.util.containers.MultiMap
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.antt.AnttElements
import com.jonnyzzz.rattle.psi.Kind
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.declaredNames
import com.jonnyzzz.rattle.psi.implementedTrait

/** Not for a variable, whose value may matter, nor for a module, which has a file. */
private fun isDeletable(element: PsiElement): Boolean =
    element is NamedElement && !element.kind.isLocal && element.kind != Kind.MODULE && element.declaration.elementType !== AnttElements.MODULE

/** Offers Safe Delete for the declarations of both languages. */
open class SourceRefactoringSupport : RefactoringSupportProvider() {
    override fun isSafeDeleteAvailable(element: PsiElement): Boolean = isDeletable(element)
}

class RattleRefactoringSupport : SourceRefactoringSupport() {
    override fun getIntroduceVariableHandler(): RefactoringActionHandler = IntroduceVariable()
}

class SafeDelete : SafeDeleteProcessorDelegateBase() {
    override fun handlesElement(element: PsiElement): Boolean = isDeletable(element)

    override fun getElementsToSearch(element: PsiElement, module: Module?, allElementsToDelete: Collection<PsiElement>): Collection<PsiElement> = listOf(element)
    override fun getAdditionalElementsToDelete(element: PsiElement, allElementsToDelete: Collection<PsiElement>, askUser: Boolean): Collection<PsiElement>? = null

    override fun findUsages(element: PsiElement, allElementsToDelete: Array<out PsiElement>, result: MutableList<in UsageInfo>): NonCodeUsageSearchInfo {
        // The equations of a definition in AnTT stand in its declaration, and go with its only name
        val deleted = allElementsToDelete.map { if (it is NamedElement && declaredNames(it.declaration).size == 1) it.declaration else it }
        fun isInside(place: PsiElement) = deleted.any { SafeDeleteProcessor.isInside(place, it) }
        ReferencesSearch.search(element).forEach { reference ->
            if (!isInside(reference.element)) result.add(SafeDeleteReferenceSimpleDeleteUsageInfo(reference.element, element, false))
        }
        return NonCodeUsageSearchInfo(::isInside, element)
    }

    override fun findConflicts(element: PsiElement, allElementsToDelete: Array<out PsiElement>, usages: Array<out UsageInfo>, conflicts: MultiMap<PsiElement, String>) {
        val impl = element.parent?.parent?.takeIf { it.elementType === RattleElements.IMPL } ?: return
        val trait = implementedTrait(impl) ?: return
        conflicts.putValue(element, "The trait $trait may need ${(element as NamedElement).name}")
    }

    override fun preprocessUsages(project: Project, usages: Array<out UsageInfo>): Array<out UsageInfo> = usages
    override fun prepareForDeletion(element: PsiElement) {}

    override fun isToSearchInComments(element: PsiElement): Boolean = false
    override fun setToSearchInComments(element: PsiElement, enabled: Boolean) {}
    override fun isToSearchForTextOccurrences(element: PsiElement): Boolean = false
    override fun setToSearchForTextOccurrences(element: PsiElement, enabled: Boolean) {}
}
