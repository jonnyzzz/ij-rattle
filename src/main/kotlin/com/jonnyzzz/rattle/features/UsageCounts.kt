package com.jonnyzzz.rattle.features

import com.intellij.codeInsight.codeVision.CodeVisionRelativeOrdering
import com.intellij.codeInsight.hints.codeVision.ReferencesCodeVisionProvider
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.impl.LoadTextUtil
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.GlobalSearchScopesCore
import com.intellij.psi.search.PsiSearchHelper
import com.intellij.psi.search.PsiSearchHelper.SearchCostResult
import com.intellij.psi.search.UsageSearchContext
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
        val scope = usableIn(target)
        // Finding out what each `new` means takes minutes in a large project
        if (isCommon(name, scope, target.kind == Kind.ANTT_NAME)) return null

        val count = AtomicInteger()
        ReferencesSearch.search(target, scope).forEach(Processor { isOwnEquation(it.element, target) || count.incrementAndGet() <= MAX_COUNT })
        return when (val found = count.get()) {
            0 -> null
            1 -> "1 usage"
            in 2..MAX_COUNT -> "$found usages"
            else -> "$MAX_COUNT+ usages"
        }
    }

    /** In AnTT, only a module and those below it can use a name without `pub`. A library's `Lib.antt` may have modules elsewhere. */
    private fun usableIn(target: NamedElement): GlobalSearchScope {
        val project = target.project
        val everywhere = GlobalSearchScope.projectScope(project)
        val declaration = target.declaration
        val file = target.containingFile.originalFile.virtualFile
        if (file == null || file.name == "Lib.antt" || target.kind != Kind.ANTT_NAME || declaration.parent !is SourceFile) return everywhere
        if (generateSequence(declaration.firstChild) { it.nextSibling }.takeWhile { it !is NamedElement }.any { it.text == "pub" }) return everywhere
        val below = file.parent?.findChild(file.nameWithoutExtension)?.takeIf { it.isDirectory }
        val own = GlobalSearchScope.fileScope(project, file)
        return if (below == null) own else own.uniteWith(GlobalSearchScopesCore.directoryScope(project, below, true))
    }

    /**
     * Whether too many files have [name]. A name in AnTT may be in more of them, since finding out what it means takes less there.
     *
     * The IDE's index has only words: for `add-neg`, it knows the files with both `add` and `neg`, so their text decides.
     */
    private fun isCommon(name: String, scope: GlobalSearchScope, isAntt: Boolean): Boolean {
        val helper = PsiSearchHelper.getInstance(scope.project ?: return true)
        if (helper.isCheapEnoughToSearch(name, scope, null) != SearchCostResult.TOO_MANY_OCCURRENCES) return false
        if (!isAntt) return true
        val isWord = name.all { it.isLetterOrDigit() || it == '_' }
        val most = if (isWord) MAX_FILES else MAX_CANDIDATES
        val candidates = ArrayList<VirtualFile>()
        if (!helper.processCandidateFilesForText(scope, UsageSearchContext.ANY, true, name) { candidates.add(it); candidates.size <= most }) return true
        if (candidates.sumOf { it.length } > MAX_SIZE) return true
        return !isWord && candidates.count { ProgressManager.checkCanceled(); name in LoadTextUtil.loadText(it) } > MAX_FILES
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
        const val MAX_FILES = 30
        const val MAX_CANDIDATES = 300
        const val MAX_SIZE = 4L * 1024 * 1024
        val COUNTED = setOf(Kind.FUNCTION, Kind.STRUCT, Kind.ENUM, Kind.TRAIT, Kind.TYPE_ALIAS, Kind.CONSTANT, Kind.MACRO)
        val ANTT_COUNTED = setOf(AnttElements.SIGNATURE, AnttElements.DATA, AnttElements.RECORD)
    }
}
