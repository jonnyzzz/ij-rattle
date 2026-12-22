package com.jonnyzzz.rattle.psi

import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementResolveResult
import com.intellij.psi.PsiPolyVariantReferenceBase
import com.intellij.psi.ResolveResult
import com.intellij.psi.impl.source.resolve.ResolveCache
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleTokens

/**
 * Finds what a name in Rattle means, by its spelling, the variables around it, and the type or module
 * in front of a `::`. Types aren't inferred, so a method may have several targets, and it is soft.
 */
class RattleReference(element: PsiElement) : PsiPolyVariantReferenceBase<PsiElement>(element, wholeRange(element), true) {
    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> =
        ResolveCache.getInstance(element.project).resolveWithCaching(this, { reference, _ ->
            PsiElementResolveResult.createResults(RattleScope.resolve(reference.element))
        }, true, incompleteCode)

    override fun handleElementRename(newElementName: String): PsiElement {
        replaceName(element.firstChild, newElementName)
        return element
    }
}

object RattleScope {
    fun resolve(element: PsiElement): List<PsiElement> {
        val name = element.text.removePrefix("r#")
        val before = PsiTreeUtil.skipWhitespacesAndCommentsBackward(element)
        if (before.elementType === RattleTokens.DOT) {
            return nearest(element, name) { it.declaration.run { kind == Kind.FIELD || kind == Kind.FUNCTION && container != null } }
        }
        val qualifier = qualifier(element, before)
        if (qualifier != null) return qualified(element, qualifier, name)
        if (PsiTreeUtil.skipWhitespacesAndCommentsForward(element).elementType === RattleTokens.BANG) {
            return nearest(element, name) { it.declaration.kind == Kind.MACRO }
        }

        // The label in `Point { x: x }` names the field even when a variable has its name.
        if (element.parent.elementType === RattleElements.BLOCK && element.parent.firstChild.elementType === RattleTokens.LBRACE &&
            PsiTreeUtil.skipWhitespacesAndCommentsForward(element).elementType === RattleTokens.COLON) {
            return nearest(element, name) { it.declaration.kind == Kind.FIELD }
        }
        variables(element).firstOrNull { it.name == name }?.let { return listOf(it) }
        topLevelNames(element.containingFile)[name]?.let { return it }
        if (PsiTreeUtil.findFirstParent(element) { it.elementType === RattleElements.USE } == null) {
            val import = imported(element.containingFile)[name]
            if (import != null) {
                resolve(import).let { if (it.isNotEmpty()) return it }
                // `a::B as C`
                val word = PsiTreeUtil.skipWhitespacesAndCommentsBackward(import)
                if (word?.text == "as") (PsiTreeUtil.skipWhitespacesAndCommentsBackward(word) as? ReferenceElement)?.let { return resolve(it) }
                return emptyList()
            }
        }
        val found = nearest(element, name) {
            it.declaration.run { !kind.isMember && (kind != Kind.FUNCTION || container == null) || kind == Kind.VARIANT }
        }
        return found.ifEmpty { LibraryIndex.crates(name, element.project).mapNotNull { Crate(it, element.manager).file("src/lib.rt") } }
    }

    /** The name in front of a `::`, also of the one in front of `{a, b}` in a `use`. */
    private fun qualifier(element: PsiElement, before: PsiElement?): String? {
        if (before?.text == "::") return PsiTreeUtil.skipWhitespacesAndCommentsBackward(before)?.let { if (it.text == ">") "" else it.text }
        val block = element.parent
        if (block.elementType !== RattleElements.BLOCK || PsiTreeUtil.findFirstParent(block) { it.elementType === RattleElements.USE } == null) return null
        val sign = PsiTreeUtil.skipWhitespacesAndCommentsBackward(block)
        return if (sign?.text == "::" && before?.text != "as") PsiTreeUtil.skipWhitespacesAndCommentsBackward(sign)?.text else null
    }

    private fun qualified(element: PsiElement, qualifier: String, name: String): List<PsiElement> = when (qualifier) {
        "crate", "super", "self" -> {
            val crate = Crate.of(element)
            val scope = crate?.scope ?: GlobalSearchScope.fileScope(element.containingFile)
            DeclarationIndex.find(name, element.project, scope) { it.isRattle && !it.declaration.kind.isMember && it.declaration.container == null }
        }
        else -> {
            val owner = if (qualifier == "Self") {
                val impl = PsiTreeUtil.findFirstParent(element) { it.elementType === RattleElements.IMPL || it.elementType === RattleElements.TRAIT }
                if (impl is NamedElement) impl.name else impl?.let(::implementedType)
            } else {
                qualifier
            }
            // A crate's own name
            val root = LibraryIndex.crates(qualifier, element.project).mapNotNull { Crate(it, element.manager).file("src/lib.rt") }
            root.flatMap { topLevelNames(it)[name].orEmpty() }.let { if (it.isNotEmpty()) return it }

            nearest(element, name) {
                val container = it.declaration.container
                // `ghost Rax` in an `impl Model for Reg` says what the variant `Reg::Rax` means
                it.declaration.kind != Kind.GHOST && (container == owner || container == null && it.file.nameWithoutExtension == owner)
            }
        }
    }

    private val Place.isRattle: Boolean get() = declaration.kind != Kind.ANTT_NAME

    /**
     * Those in the same file, or else in the same crate, or else in the standard library, or else anywhere if they
     * aren't too many to choose from.
     */
    private fun nearest(element: PsiElement, name: String, accepts: (Place) -> Boolean): List<NamedElement> {
        val project = element.project
        val all = DeclarationIndex.places(name, GlobalSearchScope.allScope(project)) { it.isRattle && accepts(it) }
        fun choose(): List<Place> {
            if (all.size <= 1) return all
            val file = element.containingFile.originalFile.virtualFile
            all.filter { it.file == file }.let { if (it.isNotEmpty()) return it }
            Crate.of(element)?.let { crate -> all.filter { VfsUtilCore.isAncestor(crate.folder, it.file, true) } }.orEmpty()
                .let { if (it.isNotEmpty()) return it }
            if (all.size <= MAX_CHOICES) return all
            val library = STANDARD_LIBRARY.flatMap { LibraryIndex.crates(it, project) }
            return all.filter { place -> library.any { VfsUtilCore.isAncestor(it, place.file, true) } }.takeIf { it.size <= MAX_CHOICES }.orEmpty()
        }
        return choose().mapNotNull { it.element(element.manager) }
    }

    fun topLevel(file: PsiElement): List<NamedElement> = file.children.filterIsInstance<NamedElement>()

    private fun topLevelNames(file: PsiElement): Map<String, List<NamedElement>> = CachedValuesManager.getCachedValue(file) {
        CachedValueProvider.Result.create(topLevel(file).filter { it.name != null }.groupBy { it.name!! }, file)
    }

    /** The last mention of each name in the file's `use` lines. */
    private fun imported(file: PsiElement): Map<String, PsiElement> = CachedValuesManager.getCachedValue(file) {
        val names: Map<String, PsiElement> = file.children.filter { it.elementType === RattleElements.USE }
            .flatMap { PsiTreeUtil.findChildrenOfType(it, ReferenceElement::class.java) }.associateBy { it.text }
        CachedValueProvider.Result.create(names, file)
    }

    /** The variables, parameters and nested items that code at [element] can see, the nearest first. */
    fun variables(element: PsiElement): Sequence<NamedElement> = sequence {
        var parent: PsiElement = element
        // A function in another sees the items around it, but not the variables
        var isInFunction = false
        while (parent !is SourceFile) {
            val owner = parent.parent ?: return@sequence
            if (parent.elementType === RattleElements.FUNCTION) isInFunction = true
            for (sibling in scopesBefore(parent)) {
                if (isInFunction && sibling.elementType !== RattleElements.TYPE_PARAMETER) continue
                when (sibling.elementType) {
                    // The `x` of `let x = |y| a` isn't in scope in `a`, but `y` is
                    RattleElements.PATTERN -> if (owner.elementType !== RattleElements.LET || !isFirstPattern(sibling)) yieldAll(bindings(sibling))
                    RattleElements.LET -> sibling.children.firstOrNull { it.elementType === RattleElements.PATTERN }?.let { yieldAll(bindings(it)) }
                    RattleElements.BLOCK -> if (owner.elementType === RattleElements.FUNCTION && sibling.firstChild.text == "(") {
                        sibling.children.filter { it.elementType === RattleElements.PATTERN }.forEach { yieldAll(bindings(it)) }
                    }
                    RattleElements.TYPE_PARAMETER -> yield(sibling as NamedElement)
                }
            }
            // Items of a block are in scope in all of it
            if (owner.elementType === RattleElements.BLOCK && owner.parent.elementType !in MEMBER_OWNERS) {
                yieldAll(scopesIn(owner).filterIsInstance<NamedElement>().filter { !it.kind.isLocal && !it.kind.isMember })
            }
            parent = owner
        }
    }

    private fun isFirstPattern(pattern: PsiElement) = pattern.parent.children.first { it.elementType === RattleElements.PATTERN } == pattern

    private fun bindings(pattern: PsiElement) = PsiTreeUtil.findChildrenOfType(pattern, NamedElement::class.java)

    private val MEMBER_OWNERS = setOf(RattleElements.IMPL, RattleElements.TRAIT, RattleElements.STRUCT, RattleElements.ENUM)
    private val STANDARD_LIBRARY = listOf("core", "alloc", "std")
    private const val MAX_CHOICES = 8
}
