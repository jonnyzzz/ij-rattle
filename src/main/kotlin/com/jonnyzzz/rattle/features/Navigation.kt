package com.jonnyzzz.rattle.features

import com.intellij.codeInsight.daemon.RelatedItemLineMarkerInfo
import com.intellij.codeInsight.daemon.RelatedItemLineMarkerProvider
import com.intellij.codeInsight.navigation.NavigationGutterIconBuilder
import com.intellij.icons.AllIcons
import com.intellij.ide.structureView.StructureViewBuilder
import com.intellij.ide.structureView.StructureViewModel
import com.intellij.ide.structureView.StructureViewModelBase
import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.ide.util.treeView.smartTree.Sorter
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.lang.Language
import com.intellij.lang.PsiStructureViewFactory
import com.intellij.navigation.ChooseByNameContributorEx
import com.intellij.navigation.ItemPresentation
import com.intellij.navigation.NavigationItem
import com.intellij.openapi.editor.Editor
import com.intellij.pom.Navigatable
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.elementType
import com.intellij.ui.breadcrumbs.BreadcrumbsProvider
import com.intellij.util.Processor
import com.intellij.util.indexing.FileBasedIndex
import com.intellij.util.indexing.FindSymbolParameters
import com.intellij.util.indexing.IdFilter
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleFile
import com.jonnyzzz.rattle.RattleLanguage
import com.jonnyzzz.rattle.RattleTokens
import com.jonnyzzz.rattle.antt.AnttElements
import com.jonnyzzz.rattle.antt.AnttFile
import com.jonnyzzz.rattle.antt.AnttLanguage
import com.jonnyzzz.rattle.psi.Crate
import com.jonnyzzz.rattle.psi.DeclarationIndex
import com.jonnyzzz.rattle.psi.Kind
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.SourceFile
import com.jonnyzzz.rattle.psi.implementedTrait
import com.jonnyzzz.rattle.psi.implementedType
import javax.swing.Icon

// The structure view

class StructureViewFactory : PsiStructureViewFactory {
    override fun getStructureViewBuilder(file: PsiFile): StructureViewBuilder = object : TreeBasedStructureViewBuilder() {
        override fun createStructureViewModel(editor: Editor?): StructureViewModel = StructureModel(file, editor)
    }
}

private class StructureModel(file: PsiFile, editor: Editor?) :
    StructureViewModelBase(file, editor, StructureElement(file)), StructureViewModel.ElementInfoProvider {
    init {
        withSuitableClasses(NamedElement::class.java)
        withSorters(Sorter.ALPHA_SORTER)
    }

    override fun isAlwaysShowsPlus(element: StructureViewTreeElement): Boolean = false
    override fun isAlwaysLeaf(element: StructureViewTreeElement): Boolean = false
}

private class StructureElement(private val element: PsiElement) : StructureViewTreeElement, ItemPresentation {
    override fun getValue(): Any = element
    override fun getPresentation(): ItemPresentation = this
    override fun getChildren(): Array<TreeElement> = structureChildren(element).map(::StructureElement).toTypedArray()

    override fun getPresentableText(): String? = when (element) {
        is PsiFile -> element.name
        is NamedElement -> element.name
        else -> implTitle(element)
    }

    override fun getIcon(unused: Boolean): Icon? = when (element) {
        is NamedElement -> element.kind.icon
        is PsiFile -> element.getIcon(0)
        else -> AllIcons.Nodes.Class
    }

    override fun navigate(requestFocus: Boolean) {
        (element as? Navigatable)?.navigate(requestFocus)
    }

    override fun canNavigate(): Boolean = (element as? Navigatable)?.canNavigate() == true
    override fun canNavigateToSource(): Boolean = canNavigate()
}

private fun implTitle(impl: PsiElement): String =
    listOfNotNull("impl", implementedTrait(impl)?.let { "$it for" }, implementedType(impl)).joinToString(" ")

internal fun structureChildren(element: PsiElement): List<PsiElement> {
    val scope = if (element.elementType === AnttElements.DECLARED_NAME) {
        // The first name of a signature stands for what is nested in it
        if (element.prevSiblingOfNames()) return emptyList()
        element.parent
    } else {
        element
    }
    return scope.children.flatMap { child ->
        when {
            child is NamedElement && child.kind.isLocal -> emptyList()
            child is NamedElement -> if (child == element || child.parent == scope && scope.elementType.let { it?.language === AnttLanguage && scope !is SourceFile }) emptyList() else listOf(child)
            child.elementType === RattleElements.IMPL -> listOf(child)
            child.elementType === RattleElements.BLOCK && scope.elementType !== RattleElements.FUNCTION && scope !is SourceFile -> structureChildren(child)
            child.elementType in ANTT_DECLARATIONS -> {
                val names = child.children.filter { it.elementType === AnttElements.DECLARED_NAME }
                // A block with no name gives its content to what is around it
                names.ifEmpty { structureChildren(child) }
            }
            else -> emptyList()
        }
    }
}

private fun PsiElement.prevSiblingOfNames() = parent.children.first { it.elementType === AnttElements.DECLARED_NAME } != this

private val ANTT_DECLARATIONS = setOf(
    AnttElements.SIGNATURE, AnttElements.DATA, AnttElements.RECORD, AnttElements.MODULE, AnttElements.RULESET,
)

class SourceBreadcrumbs : BreadcrumbsProvider {
    override fun getLanguages(): Array<Language> = arrayOf(RattleLanguage, AnttLanguage)

    override fun acceptElement(element: PsiElement): Boolean = element.elementType === RattleElements.IMPL
        || element is NamedElement && !element.kind.isLocal && element.elementType !== AnttElements.DECLARED_NAME
        || element.elementType in ANTT_DECLARATIONS && element.children.any { it is NamedElement && it.kind == Kind.ANTT_NAME }

    override fun getElementInfo(element: PsiElement): String = when (element) {
        is NamedElement -> element.name.orEmpty()
        else -> if (element.elementType === RattleElements.IMPL) implTitle(element)
        else element.children.filterIsInstance<NamedElement>().firstOrNull()?.name.orEmpty()
    }
}

// Go to Symbol and Go to Class

abstract class DeclarationContributor(private val accepts: (Kind) -> Boolean) : ChooseByNameContributorEx {
    override fun processNames(processor: Processor<in String>, scope: GlobalSearchScope, filter: IdFilter?) {
        FileBasedIndex.getInstance().processAllKeys(DeclarationIndex.NAME, processor, scope, filter)
    }

    override fun processElementsWithName(name: String, processor: Processor<in NavigationItem>, parameters: FindSymbolParameters) {
        for (element in DeclarationIndex.find(name, parameters.project, parameters.searchScope)) {
            if (accepts(element.kind) && !processor.process(element)) return
        }
    }
}

class SymbolContributor : DeclarationContributor({ true })

class TypeContributor : DeclarationContributor({ it == Kind.STRUCT || it == Kind.ENUM || it == Kind.TRAIT || it == Kind.TYPE_ALIAS })

// From code to its proofs, and back

class ProofLineMarkers : RelatedItemLineMarkerProvider() {
    override fun getName(): String = "Proofs of Rattle code"

    override fun collectNavigationMarkers(element: PsiElement, result: MutableCollection<in RelatedItemLineMarkerInfo<*>>) {
        // Markers belong to leaves
        if (element.firstChild != null) return
        val named = element.parent as? NamedElement ?: return
        if (named.nameIdentifier != element) return
        val crate = Crate.of(named) ?: return
        when {
            named.containingFile is RattleFile && element.elementType === RattleTokens.IDENTIFIER && named.kind in PROVED -> {
                val proofs = crate.proofsOf(named).ifEmpty { return }
                result.add(
                    NavigationGutterIconBuilder.create(AllIcons.Gutter.ImplementedMethod).setTargets(proofs)
                        .setTooltipText("Go to the proofs of '${named.name}'").setPopupTitle("Proofs of '${named.name}'")
                        .createLineMarkerInfo(element)
                )
            }
            named.containingFile is AnttFile && named.kind == Kind.ANTT_NAME && isProof(named, crate) -> {
                val code = crate.codeFor(named.name!!) ?: return
                result.add(
                    NavigationGutterIconBuilder.create(AllIcons.Gutter.ImplementingMethod).setTarget(code)
                        .setTooltipText("Go to '${code.name}', which this is about").createLineMarkerInfo(element)
                )
            }
        }
    }

    private fun isProof(name: NamedElement, crate: Crate): Boolean {
        val file = name.containingFile.originalFile.virtualFile ?: return false
        return '-' in name.name!! && crate.folder.findChild("proofs")?.let { com.intellij.openapi.vfs.VfsUtilCore.isAncestor(it, file, true) } == true
    }

    private companion object {
        val PROVED = setOf(Kind.FUNCTION, Kind.STRUCT, Kind.ENUM, Kind.CONSTANT)
    }
}
