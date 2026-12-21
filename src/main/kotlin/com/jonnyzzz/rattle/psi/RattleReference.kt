package com.jonnyzzz.rattle.psi

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementResolveResult
import com.intellij.psi.PsiPolyVariantReferenceBase
import com.intellij.psi.ResolveResult
import com.intellij.psi.impl.source.resolve.ResolveCache
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleFile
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
            return nearest(element, name) { it.kind == Kind.FIELD || it.kind == Kind.FUNCTION && it.container != null }
        }
        val qualifier = qualifier(element, before)
        if (qualifier != null) return qualified(element, qualifier, name)
        if (PsiTreeUtil.skipWhitespacesAndCommentsForward(element).elementType === RattleTokens.BANG) {
            return nearest(element, name) { it.kind == Kind.MACRO }
        }

        variables(element).firstOrNull { it.name == name }?.let { return listOf(it) }
        // `Point { x: 1 }`
        if (PsiTreeUtil.skipWhitespacesAndCommentsForward(element).elementType === RattleTokens.COLON) {
            return nearest(element, name) { it.kind == Kind.FIELD }
        }
        topLevel(element.containingFile).filter { it.name == name }.let { if (it.isNotEmpty()) return it }
        if (PsiTreeUtil.findFirstParent(element) { it.elementType === RattleElements.USE } == null) {
            val import = imported(element.containingFile).lastOrNull { it.text == name }
            if (import != null) {
                resolve(import).let { if (it.isNotEmpty()) return it }
                // `a::B as C`
                val word = PsiTreeUtil.skipWhitespacesAndCommentsBackward(import)
                if (word?.text == "as") (PsiTreeUtil.skipWhitespacesAndCommentsBackward(word) as? ReferenceElement)?.let { return resolve(it) }
                return emptyList()
            }
        }
        val found = nearest(element, name) { !it.kind.isMember && (it.kind != Kind.FUNCTION || it.container == null) || it.kind == Kind.VARIANT }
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
            DeclarationIndex.find(name, element.project, scope).filter { it.containingFile is RattleFile && !it.kind.isMember && it.container == null }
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
            root.flatMap(::topLevel).filter { it.name == name }.let { if (it.isNotEmpty()) return it }

            nearest(element, name) {
                val container = it.container
                // `ghost Rax` in an `impl Model for Reg` says what the variant `Reg::Rax` means
                it.kind != Kind.GHOST &&
                                (container == owner || container == null && it.containingFile.originalFile.virtualFile?.nameWithoutExtension == owner)
            }
        }
    }

    /** Those in the same file, or else in the same crate, or else anywhere if they aren't too many to choose from. */
    private fun nearest(element: PsiElement, name: String, accepts: (NamedElement) -> Boolean): List<NamedElement> {
        val project = element.project
        val all = DeclarationIndex.find(name, project, GlobalSearchScope.allScope(project)).filter { it.containingFile is RattleFile && accepts(it) }
        if (all.size <= 1) return all
        val file = element.containingFile.originalFile
        all.filter { it.containingFile == file }.let { if (it.isNotEmpty()) return it }
        Crate.of(element)?.scope?.let { scope -> all.filter { scope.contains(it.containingFile.virtualFile) } }.orEmpty()
            .let { if (it.isNotEmpty()) return it }
        return all.takeIf { it.size <= MAX_CHOICES }.orEmpty()
    }

    fun topLevel(file: PsiElement): List<NamedElement> = file.children.filterIsInstance<NamedElement>()

    private fun imported(file: PsiElement): List<PsiElement> =
        file.children.filter { it.elementType === RattleElements.USE }.flatMap { PsiTreeUtil.findChildrenOfType(it, ReferenceElement::class.java) }

    /** The variables, parameters and nested items that code at [element] can see, the nearest first. */
    fun variables(element: PsiElement): Sequence<NamedElement> = sequence {
        var parent: PsiElement = element
        while (parent !is SourceFile) {
            val owner = parent.parent ?: return@sequence
            var sibling = parent.prevSibling
            while (sibling != null) {
                when (sibling.elementType) {
                    // The `x` of `let x = a` isn't in scope in `a`
                    RattleElements.PATTERN -> if (owner.elementType !== RattleElements.LET) yieldAll(bindings(sibling))
                    RattleElements.LET -> sibling.children.firstOrNull { it.elementType === RattleElements.PATTERN }?.let { yieldAll(bindings(it)) }
                    RattleElements.BLOCK -> if (owner.elementType === RattleElements.FUNCTION && sibling.firstChild.text == "(") {
                        sibling.children.filter { it.elementType === RattleElements.PATTERN }.forEach { yieldAll(bindings(it)) }
                    }
                    RattleElements.TYPE_PARAMETER -> yield(sibling as NamedElement)
                }
                sibling = sibling.prevSibling
            }
            // Items of a block are in scope in all of it
            if (owner.elementType === RattleElements.BLOCK && owner.parent.elementType !in MEMBER_OWNERS) {
                yieldAll(owner.children.filterIsInstance<NamedElement>().filter { !it.kind.isLocal && !it.kind.isMember })
            }
            parent = owner
        }
    }

    private fun bindings(pattern: PsiElement) = PsiTreeUtil.findChildrenOfType(pattern, NamedElement::class.java)

    private val MEMBER_OWNERS = setOf(RattleElements.IMPL, RattleElements.TRAIT, RattleElements.STRUCT, RattleElements.ENUM)
    private const val MAX_CHOICES = 8
}
