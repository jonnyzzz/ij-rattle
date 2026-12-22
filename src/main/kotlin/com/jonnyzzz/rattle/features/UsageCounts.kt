package com.jonnyzzz.rattle.features

import com.intellij.codeInsight.codeVision.CodeVisionRelativeOrdering
import com.intellij.codeInsight.hints.codeVision.ReferencesCodeVisionProvider
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.PsiSearchHelper
import com.intellij.psi.search.PsiSearchHelper.SearchCostResult
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.psi.util.elementType
import com.intellij.util.Processor
import com.jonnyzzz.rattle.antt.AnttElements
import com.jonnyzzz.rattle.psi.Kind
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.SourceFile
import com.jonnyzzz.rattle.psi.declaredNames
import java.awt.event.MouseEvent
import java.util.concurrent.atomic.AtomicInteger

/** Shows `3 usages` above a declaration. */
class UsageCounts : ReferencesCodeVisionProvider() {
    override val id: String get() = "com.jonnyzzz.rattle.usages"
    override val relativeOrderings: List<CodeVisionRelativeOrdering> get() = emptyList()

    override fun acceptsFile(file: PsiFile): Boolean = file is SourceFile
    override fun acceptsElement(element: PsiElement): Boolean = counted(element) != null

    /** Nothing instead of "no usages": the plugin can't follow every name, so there may be some. */
    override fun getHint(element: PsiElement, file: PsiFile): String? {
        val target = counted(element) ?: return null
        val name = target.name ?: return null
        // The index of words has no operators, and looking for them reads every file
        if (name.none(Char::isLetterOrDigit) || '◌' in name) return null
        val scope = GlobalSearchScope.projectScope(target.project)
        // Finding out what each `new` means takes minutes in a large project
        val cost = PsiSearchHelper.getInstance(target.project).isCheapEnoughToSearch(name, scope, null)
        if (cost == SearchCostResult.TOO_MANY_OCCURRENCES) return null

        val count = AtomicInteger()
        ReferencesSearch.search(target, scope).forEach(Processor { isOwnEquation(it.element, target) || count.incrementAndGet() <= MAX_COUNT })
        return when (val found = count.get()) {
            0 -> null
            1 -> "1 usage"
            in 2..MAX_COUNT -> "$found usages"
            else -> "$MAX_COUNT+ usages"
        }
    }

    override fun handleClick(editor: Editor, element: PsiElement, event: MouseEvent?) {
        super.handleClick(editor, counted(element) ?: return, event)
    }

    /** What the count above [element] is for. In AnTT, [element] is the whole declaration, since `pub` may stand in front of the name. */
    private fun counted(element: PsiElement): NamedElement? = when {
        element is NamedElement -> element.takeIf { it.kind in COUNTED }
        element.elementType !in ANTT_COUNTED -> null
        element.parent !is SourceFile && element.parent.elementType !== AnttElements.MODULE -> null
        else -> declaredNames(element).singleOrNull()
    }

    /** The `f` in front of `f x = x` belongs to the definition of `f`. */
    private fun isOwnEquation(mention: PsiElement, target: NamedElement): Boolean {
        val pattern = mention.parent
        return pattern.elementType === AnttElements.PATTERN && pattern.parent.elementType === AnttElements.CLAUSE
            && pattern.parent.parent == target.declaration
    }

    private companion object {
        const val MAX_COUNT = 100
        val COUNTED = setOf(Kind.FUNCTION, Kind.STRUCT, Kind.ENUM, Kind.TRAIT, Kind.TYPE_ALIAS, Kind.CONSTANT, Kind.MACRO)
        val ANTT_COUNTED = setOf(AnttElements.SIGNATURE, AnttElements.DATA, AnttElements.RECORD)
    }
}
