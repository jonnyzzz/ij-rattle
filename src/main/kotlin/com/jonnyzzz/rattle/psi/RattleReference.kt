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
    // The IDE's cache, and its guard against endless recursion, find a mention's earlier reference by these
    override fun equals(other: Any?): Boolean = other is RattleReference && other.element == element
    override fun hashCode(): Int = element.hashCode()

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
        val before = back(element)
        val after = next(element)
        if (before?.text == "$") return macroVariable(element, name)
        if (before.elementType === RattleTokens.DOT) return member(element, name)
        if (isInUse(element)) {
            // `a::B as C`
            if (before?.text == "as") return targets(back(before))
            Modules.meaning(element).let { if (it.isNotEmpty()) return it }
        }
        val use = Modules.Use.of(element)
        val qualifier = Modules.qualifier(element)
        if (qualifier != null) return qualified(element, qualifier, name, use)

        // The label in `Point { x: x }` names the field even when a variable has its name.
        if (element.parent.elementType === RattleElements.BLOCK && element.parent.firstChild.elementType === RattleTokens.LBRACE && after.elementType === RattleTokens.COLON) {
            val type = back(element.parent) as? ReferenceElement
            val fields = type?.let(::targets).orEmpty().flatMap { Modules.membersIn(it, name) }.filter { it.kind == Kind.FIELD }
            return fields.ifEmpty { nearest(element, name) { it.declaration.kind == Kind.FIELD } }
        }
        // The `Item` of `Iterator<Item = u8>`
        if (after?.text == "=" && (before?.text == "<" || before.elementType === RattleTokens.COMMA) && angleOwner(element) != null) {
            return associated(angleOwner(element)!!, name).ifEmpty { ofTraits(element, name) }
        }
        return unqualified(element, name, use)
    }

    private fun isInUse(element: PsiElement) = PsiTreeUtil.findFirstParent(element) { it.elementType === RattleElements.USE } != null

    private fun unqualified(element: PsiElement, name: String, use: Modules.Use): List<PsiElement> {
        if (Modules.isFromCrate(element)) return Modules.crates(name, element)
        val isMacro = use == Modules.Use.MACRO
        val isUse = isInUse(element)
        if (!isUse) {
            if (!isMacro) variables(element).firstOrNull { it.name == name }?.let { return listOf(it) }
            var block = element.parent
            while (block != null && block !is SourceFile) {
                if (block.elementType === RattleElements.BLOCK) Modules.imported(block, name, use).let { if (it.isNotEmpty()) return it }
                block = block.parent
            }
            Modules.find(Modules.around(element), name, use).let { if (it.isNotEmpty()) return it }
        }
        for (crate in STANDARD_LIBRARY) for (root in Modules.crates(crate, element)) {
            for (prelude in Modules.find(root, "prelude", Modules.Use.PATH)) {
                Modules.find(prelude, name, use).let { if (it.isNotEmpty()) return it }
                // What only code that may panic has
                for (part in Modules.find(prelude, "unconfined", Modules.Use.PATH)) Modules.find(part, name, use).let { if (it.isNotEmpty()) return it }
            }
        }
        Modules.crates(name, element).let { if (it.isNotEmpty()) return it }
        // An import says that it is none of those that share its name elsewhere, unless what it leads to isn't here
        val file = element.containingFile
        if (!isUse && Modules.isImported(file, name)) return emptyList()
        return nearest(element, name) {
            if (isMacro) it.declaration.kind == Kind.MACRO
            else it.declaration.run { !kind.isMember && (kind != Kind.FUNCTION && kind != Kind.TYPE_ALIAS && kind != Kind.CONSTANT || container == null) || kind == Kind.VARIANT }
        }
    }

    private fun qualified(element: PsiElement, qualifier: PsiElement, name: String, use: Modules.Use): List<PsiElement> {
        if (qualifier.text == "Self") {
            val scope = PsiTreeUtil.findFirstParent(element) { it.elementType === RattleElements.IMPL || it.elementType === RattleElements.TRAIT || it.elementType === RattleElements.STRUCT || it.elementType === RattleElements.ENUM }
            if (scope != null) Modules.membersIn(scope, name).let { if (it.isNotEmpty()) return it }
            val own = Types.own(element) ?: return emptyList()
            return ofType(element, own, name).ifEmpty { ofTraits(element, name) }
        }
        val owners = Modules.keyword(qualifier)?.let(::listOf) ?: targets(qualifier)
        for (owner in owners) {
            val found = when (owner.elementType) {
                RattleElements.MODULE -> Modules.find(owner, name, use)
                RattleElements.TYPE_PARAMETER -> ofBounds(owner, name).ifEmpty { ofTraits(element, name) }
                RattleElements.TYPE_ALIAS -> associated(owner, name).ifEmpty {
                    Types.at(next(generateSequence(owner.firstChild) { it.nextSibling }.firstOrNull { it.text == "=" }))
                        ?.let { ofType(element, it, name) }.orEmpty()
                }
                RattleElements.STRUCT, RattleElements.ENUM, RattleElements.TRAIT -> associated(owner, name).ifEmpty { ofTraits(element, name) }
                else -> if (owner is SourceFile) Modules.find(owner, name, use) else emptyList()
            }
            if (found.isNotEmpty()) return found
        }
        val owner = qualifier.text
        nearest(element, name) {
            val container = it.declaration.container
            // `ghost Rax` in an `impl Model for Reg` says what the variant `Reg::Rax` means
            it.declaration.kind != Kind.GHOST && (container == owner || container == null && it.file.nameWithoutExtension == owner)
        }.let { if (it.isNotEmpty()) return it }
        return if (owners.isEmpty()) ofTraits(element, name) else emptyList()
    }

    // Members of types

    /** What [type], a declaration, and the `impl`s of it have as [name]. */
    private fun associated(type: PsiElement, name: String): List<NamedElement> {
        Modules.membersIn(type, name).let { if (it.isNotEmpty()) return it }
        val owner = (type as? NamedElement)?.name ?: return emptyList()
        return nearest(type, name) { it.declaration.run { kind != Kind.GHOST && kind != Kind.FIELD && container == owner } }
    }

    private fun ofType(element: PsiElement, type: RattleType, name: String): List<NamedElement> {
        val mention = type.mention
        val declarations = if (mention is NamedElement) listOf(mention) else targets(mention)
        for (declaration in declarations) {
            val found = when (declaration.elementType) {
                RattleElements.TYPE_PARAMETER -> ofBounds(declaration, name)
                RattleElements.TYPE_ALIAS -> emptyList()
                else -> associatedOrField(declaration, name)
            }
            if (found.isNotEmpty()) return found
        }
        return if (declarations.isEmpty()) nearest(element, name) { it.declaration.container == type.name && it.declaration.kind != Kind.GHOST } else emptyList()
    }

    private fun associatedOrField(type: PsiElement, name: String) = Modules.membersIn(type, name).filter { it.kind != Kind.GHOST }.ifEmpty { associated(type, name) }

    /** What the traits in `T: A + B` have, also those behind a `where`. */
    private fun ofBounds(parameter: PsiElement, name: String): List<NamedElement> =
        bounds(parameter).firstNotNullOfOrNull { trait -> Modules.membersIn(trait, name).takeIf { it.isNotEmpty() } }.orEmpty()

    /** The traits in `T: A + B`, also those behind a `where`. */
    internal fun bounds(parameter: PsiElement): Sequence<PsiElement> {
        val owner = parameter.parent ?: return emptySequence()
        fun mentions(first: PsiElement?): List<PsiElement> {
            val found = mutableListOf<PsiElement>()
            var angles = 0
            for (part in generateSequence(first) { it.nextSibling }) {
                val text = if (part.firstChild == null) part.text else ""
                if (angles == 0 && text in setOf(",", ">", "where", "=", ";", "->") || part.elementType === RattleElements.BLOCK && part.firstChild.text == "{") break
                if (text == "<") angles++
                if (text == ">" || text == ">>") angles -= text.length
                if (part is ReferenceElement && angles == 0 && next(part)?.text != "::") found.add(part)
            }
            return found
        }
        val name0 = (parameter as NamedElement).name
        val where = owner.children.filter { it is ReferenceElement && it.text == name0 && next(it)?.text == ":" }
        return (listOf(parameter) + where).asSequence().flatMap { mentions(it.nextSibling) }
            .flatMap { bound -> if (Modules.qualifier(bound) != null) Modules.meaning(bound) else targets(bound) }.filter { it.elementType === RattleElements.TRAIT }
    }

    /** Traits declare it, if there are only a few of them that may be meant. */
    private fun ofTraits(element: PsiElement, name: String): List<NamedElement> =
        nearest(element, name) { it.declaration.run { kind != Kind.GHOST && kind != Kind.FIELD && kind != Kind.VARIANT && container != null && path == "$container-$name" } }
            .filter { it.parent?.parent.elementType === RattleElements.TRAIT }

    private fun member(element: PsiElement, name: String): List<PsiElement> {
        Types.of(back(back(element)))?.let { type ->
            for (one in Types.inside(type)) ofType(element, one, name).let { if (it.isNotEmpty()) return it }
            ofTraits(element, name).let { if (it.isNotEmpty()) return it }
        }
        return nearest(element, name) { it.declaration.run { kind == Kind.FIELD || kind == Kind.FUNCTION && container != null } }
    }

    /** The `Iterator` of `Iterator<Item = u8>`, given the `Item`. */
    private fun angleOwner(element: PsiElement): PsiElement? {
        var angles = 0
        for (part in generateSequence(element.prevSibling) { it.prevSibling }) {
            if (part.elementType === RattleTokens.SEMICOLON) return null
            if (part.elementType !== RattleTokens.OPERATOR) continue
            if (part.text == ">" || part.text == ">>") angles += part.text.length
            if (part.text == "<" && --angles < 0) return targets(back(part)).firstOrNull { it.elementType === RattleElements.TRAIT }
        }
        return null
    }

    /** The `$a:expr` that a `$a` of a macro's rule means. */
    private fun macroVariable(element: PsiElement, name: String): List<PsiElement> {
        val rules = generateSequence(element.parent) { it.parent }.takeWhile { it !is SourceFile }.toList()
        val macro = rules.indexOfFirst { it.elementType === RattleElements.MACRO }
        var part: PsiElement = rules.getOrNull(macro - 2) ?: return emptyList()
        if (back(part)?.text == "=>") part = back(back(part)) ?: return emptyList()
        return PsiTreeUtil.findChildrenOfType(part, ReferenceElement::class.java)
            .filter { it.text == name && back(it)?.text == "$" && next(it)?.text == ":" }.take(1)
    }

    private val Place.isRattle: Boolean get() = declaration.kind != Kind.ANTT_NAME

    /**
     * Those in the same file, or else in the same crate, or else in the standard library, or else anywhere if they
     * aren't too many to choose from.
     */
    internal fun nearest(element: PsiElement, name: String, accepts: (Place) -> Boolean): List<NamedElement> {
        val project = element.project
        val all = withoutLinks(DeclarationIndex.places(name, GlobalSearchScope.allScope(project)) { it.isRattle && accepts(it) })
        fun choose(): List<Place> {
            if (all.size <= 1) return all
            val file = element.containingFile.originalFile.virtualFile
            all.filter { it.file == file }.let { if (it.isNotEmpty()) return it }
            Crate.of(element)?.let { crate -> all.filter { place -> crate.folders.any { VfsUtilCore.isAncestor(it, place.file, true) } } }.orEmpty()
                .let { if (it.isNotEmpty()) return it }
            if (all.size <= MAX_CHOICES) return all
            val library = STANDARD_LIBRARY.flatMap { LibraryIndex.crates(it, project) }
            return all.filter { place -> library.any { VfsUtilCore.isAncestor(it, place.file, true) } }.takeIf { it.size <= MAX_CHOICES }.orEmpty()
        }
        return choose().mapNotNull { it.element(element.manager) }
    }

    /** A file that others are links to counts only as one of these, since they are where a crate has it. */
    private fun withoutLinks(places: List<Place>): List<Place> {
        if (places.size < 2) return places
        val linked = places.mapNotNullTo(mutableSetOf()) { place -> place.file.canonicalPath?.takeIf { it != place.file.path } }
        return if (linked.isEmpty()) places else places.filter { it.file.path !in linked }
    }

    fun topLevel(file: PsiElement): List<NamedElement> = file.children.filterIsInstance<NamedElement>()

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
    internal val STANDARD_LIBRARY = listOf("std", "core", "alloc")
    private const val MAX_CHOICES = 8
}
