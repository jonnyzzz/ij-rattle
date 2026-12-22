package com.jonnyzzz.rattle.psi

import com.intellij.psi.PsiElement
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements

/** All that a type or a module has, for completion. [RattleScope] finds one of them by its name. */
object Members {
    /** The fields and methods for the code behind `a.`, where `a` has this [type]. The nearest of a name comes first, and hides the others. */
    fun ofValue(type: RattleType, from: PsiElement): List<NamedElement> =
        Types.inside(type).flatMap { ofType(it, from) }.filter { it.kind == Kind.FIELD || isMethod(it) }.distinctBy { it.name }.toList()

    /** What the traits of the crate have. Some may do it for a type in ways that aren't known here. */
    fun ofTraits(crate: Crate): List<NamedElement> =
        crate.members.values.asSequence().flatten().filter { it.declaration.run { kind == Kind.FUNCTION && path == "$container-${path.substringAfterLast('-')}" } }
            .mapNotNull { it.element(crate.manager) }.filter { it.parent?.parent.elementType === RattleElements.TRAIT && isMethod(it) }.toList()

    /** What may follow the `::` in front of [element]. */
    fun behind(element: PsiElement): List<NamedElement> {
        val qualifier = Modules.qualifier(element) ?: return emptyList()
        val own = if (qualifier.text == "Self") Types.own(element) else null
        val found = if (own != null) ofType(own, element)
        else (Modules.keyword(qualifier)?.let(::listOf) ?: targets(qualifier)).flatMap { owner ->
            when {
                owner is SourceFile || owner.elementType === RattleElements.MODULE -> Modules.members(owner).filter { isVisible(it, element) }
                owner.elementType === RattleElements.TYPE_ALIAS ->
                    Types.at(next(generateSequence(owner.firstChild) { it.nextSibling }.firstOrNull { it.text == "=" }))?.let { ofType(it, element) }.orEmpty()
                else -> ofDeclaration(owner, element)
            }
        }
        return found.filter { it.kind != Kind.FIELD }.distinctBy { it.name to it.kind }
    }

    private fun ofType(type: RattleType, from: PsiElement): List<NamedElement> {
        val declarations = Types.declarations(type).ifEmpty { RattleScope.nearest(from, type.name) { it.declaration.kind in TYPES } }
        if (declarations.isNotEmpty()) return declarations.flatMap { ofDeclaration(it, from) }
        // `str` and `[T]` have no declaration, but the traits that the library has for them do
        val crates = (standardCrates(from) + listOfNotNull(Crate.of(from))).distinctBy { it.folder }
        return withTraits(crates.flatMap { it.members[type.name].orEmpty() }.mapNotNull { it.element(from.manager) }.filter { it.parent?.parent.elementType === RattleElements.IMPL })
            .filter { it.kind != Kind.GHOST && isVisible(it, from) }
    }

    private fun standardCrates(from: PsiElement): List<Crate> = RattleScope.STANDARD_LIBRARY.flatMap { LibraryIndex.crates(it, from) }.map { Crate(it, from.manager) }

    private fun ofDeclaration(type: PsiElement, from: PsiElement): List<NamedElement> {
        if (type.elementType === RattleElements.TYPE_PARAMETER) return RattleScope.bounds(type).flatMap { Modules.membersIn(it) }.filter { it.kind != Kind.GHOST }.toList()
        if (type !is NamedElement || type.kind !in TYPES) return emptyList()
        return (Modules.membersIn(type) + withTraits(ofImplementations(type, from))).filter { it.kind != Kind.GHOST && it.name != null && isVisible(it, from) }
    }

    /** With what their traits do for a type that doesn't do it itself. */
    private fun withTraits(implemented: List<NamedElement>): List<NamedElement> =
        implemented + implemented.mapNotNull { it.parent?.parent }.distinct().flatMap { impl ->
            val trait = implementedTrait(impl)
            if (trait == null) emptyList() else targets(impl.children.firstOrNull { it is ReferenceElement && it.text == trait }).filter { it.elementType === RattleElements.TRAIT }
        }.distinct().flatMap { Modules.membersIn(it) }

    /** From the `impl`s in the crate of the type, and in the one that uses it. The crates of the standard library add to each other's types. */
    private fun ofImplementations(type: NamedElement, from: PsiElement): List<NamedElement> {
        val name = type.name ?: return emptyList()
        val file = type.containingFile.originalFile.virtualFile ?: return emptyList()
        val standard = standardCrates(from)
        val own = Crate.of(type)
        val crates = (listOfNotNull(own, Crate.of(from)) + standard.takeIf { all -> all.any { it.folder == own?.folder } }.orEmpty()).distinctBy { it.folder }
        val places = if (crates.isEmpty()) DeclarationIndex.declarations(file, type.project).values.flatten().filter { it.container == name }.map { Place(file, it) }
        else crates.flatMap { it.members[name].orEmpty() }
        // Of several types with that name, the `impl` says which it is for
        val isAmbiguous = crates.any { crate -> DeclarationIndex.places(name, crate.scope) { it.declaration.kind in TYPES }.size > 1 }
        return places.filter { it.declaration.kind != Kind.FIELD && it.declaration.kind != Kind.GHOST }
            .mapNotNull { it.element(type.manager) }.filter { member ->
                val impl = member.parent?.parent
                impl.elementType === RattleElements.IMPL && (!isAmbiguous || targets(implementedMention(impl!!)).any { it.containingFile?.originalFile?.virtualFile == file })
            }
    }

    /** Whether [from] can use it, if that is in another crate. */
    private fun isVisible(member: NamedElement, from: PsiElement): Boolean {
        val owner = member.parent?.parent
        if (member.kind == Kind.VARIANT || owner.elementType === RattleElements.TRAIT || owner.elementType === RattleElements.IMPL && implementedTrait(owner!!) != null) return true
        if (Crate.of(member)?.folder == Crate.of(from)?.folder) return true
        val pub = generateSequence(member.firstChild) { it.nextSibling }.firstOrNull { it.text == "pub" } ?: return false
        return next(pub).elementType !== RattleElements.BLOCK
    }

    /** What stands behind the name of [member], without its type parameters: `F: Fn(A) -> B` has a `(` and a `->` too. */
    private fun behindName(member: NamedElement): Sequence<PsiElement> = sequence {
        var angles = 0
        for (part in generateSequence(member.nameIdentifier?.nextSibling) { it.nextSibling }) {
            val leaf = if (part.firstChild == null) part.text else ""
            if (leaf == "<") angles++
            if (angles == 0) yield(part)
            if (leaf == ">" || leaf == ">>") angles -= leaf.length
        }
    }

    private fun parameterBlock(function: NamedElement): PsiElement? = behindName(function).firstOrNull { it.elementType === RattleElements.BLOCK && it.firstChild.text == "(" }

    private fun isMethod(member: NamedElement): Boolean = member.kind == Kind.FUNCTION && SELF.containsMatchIn(parameterBlock(member)?.text.orEmpty())

    /** `(by: u8)` for a function, without its `self`. */
    fun parameters(function: NamedElement): String? =
        if (function.kind != Kind.FUNCTION) null else parameterBlock(function)?.text?.replace(SELF, "(")?.replace(SPACE, " ")

    /** What a function returns, or the type of a field or a constant. */
    fun typeOf(member: NamedElement): String? {
        val sign = when (member.kind) {
            Kind.FUNCTION -> "->"
            Kind.FIELD, Kind.CONSTANT -> ":"
            else -> return null
        }
        return typeText(next(behindName(member).firstOrNull { it.text == sign }) ?: return null)
    }

    /** The text of the type that starts at [first]. */
    fun typeText(first: PsiElement): String {
        val text = StringBuilder()
        var angles = 0
        for (part in generateSequence(first) { it.nextSibling }) {
            val leaf = if (part.firstChild == null) part.text else ""
            if (part.elementType === RattleElements.CLAUSE || part.elementType === RattleElements.BLOCK && part.firstChild.text == "{") break
            if (leaf in ENDS || angles == 0 && leaf == ",") break
            if (leaf == "<") angles++
            if (leaf == ">" || leaf == ">>") angles -= leaf.length
            text.append(part.text)
        }
        return text.trim().replace(SPACE, " ")
    }

    private val TYPES = setOf(Kind.STRUCT, Kind.ENUM, Kind.TRAIT)
    private val ENDS = setOf("=", ";", "where", ")", "}")
    private val SPACE = Regex("\\s+")
    private val SELF = Regex("^\\(\\s*(?:&\\s*(?:'\\w+\\s+)?)?(?:mut\\s+)?self\\b(?:\\s*:[^,)]*)?\\s*,?\\s*")
}
