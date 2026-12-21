package com.jonnyzzz.rattle.psi

import com.intellij.openapi.vfs.VirtualFile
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
import com.jonnyzzz.rattle.RattleFile
import com.jonnyzzz.rattle.antt.AnttElements
import com.jonnyzzz.rattle.antt.AnttTokens

/**
 * Finds what a name in AnTT means, by the file's binders, declarations and imports.
 *
 * It is soft, since types aren't known here: what a build generates has no file to lead to, and
 * a record's field is found only if its name leaves no doubt.
 */
class AnttReference(element: PsiElement) : PsiPolyVariantReferenceBase<PsiElement>(element, wholeRange(element), true) {
    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> =
        ResolveCache.getInstance(element.project).resolveWithCaching(this, { reference, _ ->
            PsiElementResolveResult.createResults(AnttScope.resolve(reference.element))
        }, true, incompleteCode)

    override fun handleElementRename(newElementName: String): PsiElement {
        replaceName(element.firstChild, newElementName)
        return element
    }
}

object AnttScope {
    /** Whether [name], as code has it, means what is declared as [declared]: `+` is a part of `◌+◌`. */
    fun matches(name: String, declared: String?): Boolean =
        name == declared || declared != null && '◌' in declared && declared.split('◌').any { it.isNotEmpty() && (it == name || it == name.trim('◌')) }

    fun resolve(element: PsiElement): List<PsiElement> {
        val name = element.text.removeSurrounding("«", "»")
        if (element.elementType === AnttElements.BINDER) return defined(element, name).ifEmpty { constructors(element, name) }

        val path = path(element)
        val import = PsiTreeUtil.findFirstParent(element) { it.elementType === AnttElements.IMPORT }
        if (import != null) {
            val isItem = isItem(element)
            val module = if (isItem) importPath(import) + path else path
            // A name in a list may be a path itself, as in `from lib.Data use Nat.ℕ`
            return if (isItem) item(module, element) else moduleFiles(module + name, element)
        }
        return if (path.isEmpty()) unqualified(element, name) else qualified(element, path, name)
    }

    /** The names in front of it, with dots between: `a`, `b` for the `c` of `a.b.c`. */
    private fun path(element: PsiElement): List<String> {
        val path = ArrayDeque<String>()
        var dot = element.prevSibling
        while (dot.elementType === AnttTokens.DOT) {
            val before = dot.prevSibling
            if (before.elementType !== AnttElements.REFERENCE) return if (before == null) path else listOf("") + path
            path.addFirst(before.text)
            dot = before.prevSibling
        }
        return path
    }

    // Names in scope

    fun unqualified(element: PsiElement, name: String): List<PsiElement> {
        binder(element) { it.name == name }?.let { return listOf(it) }
        visible(element).filter { matches(name, it.name) }.ifNotEmpty { return it }
        imported(element.containingFile, name).ifNotEmpty { return it }
        return if (element.containingFile is RattleFile) codeInClause(element, name) else emptyList()
    }

    private inline fun <T> List<T>.ifNotEmpty(use: (List<T>) -> Unit) {
        if (isNotEmpty()) use(this)
    }

    /** The nearest variable around [element] that [accepts] takes. */
    fun binder(element: PsiElement, accepts: (NamedElement) -> Boolean): NamedElement? {
        var parent: PsiElement = element
        while (parent !is SourceFile) {
            var sibling = parent.prevSibling
            while (sibling != null) {
                boundIn(sibling, parent.parent).lastOrNull { accepts(it) && !isMention(it) }?.let { return it }
                sibling = sibling.prevSibling
            }
            parent = parent.parent ?: return null
        }
        return null
    }

    /** What [part] binds for the text behind it. */
    private fun boundIn(part: PsiElement, parent: PsiElement?): Collection<NamedElement> = when (part.elementType) {
        // The `x` of `let x = a` isn't in scope in `a`
        AnttElements.PATTERN -> if (parent.elementType === AnttElements.LET) emptyList() else binders(part)
        AnttElements.LET -> part.children.firstOrNull { it.elementType === AnttElements.PATTERN }?.let(::binders).orEmpty()
        // `(a b : A) → ..`
        AnttElements.BLOCK -> part.children.filterIsInstance<NamedElement>()
        // `mod M (A : Type 0) where` over a whole file
        AnttElements.MODULE -> if (part.children.any { it is SourceElement && it.elementType in DECLARATIONS }) emptyList()
        else part.children.filter { it.elementType === AnttElements.BLOCK }.flatMap { it.children.filterIsInstance<NamedElement>() }
        else -> emptyList()
    }

    private fun binders(part: PsiElement) =
        PsiTreeUtil.findChildrenOfType(part, NamedElement::class.java).filter { it.elementType === AnttElements.BINDER }

    /** Whether what looks like a variable in a pattern is a constructor, or the name that the equation defines. */
    private fun isMention(binder: NamedElement) =
        PsiTreeUtil.findFirstParent(binder) { it.elementType === AnttElements.PATTERN } != null &&
            (defined(binder, binder.name!!).isNotEmpty() || constructors(binder, binder.name!!).isNotEmpty())

    /** The declaration of the `f` that starts the equation `f x = a`. */
    private fun defined(element: PsiElement, name: String): List<PsiElement> {
        val clause = element.parent.parent
        if (element.parent.elementType !== AnttElements.PATTERN || clause.elementType !== AnttElements.CLAUSE) return emptyList()
        return declaredNames(clause.parent).filter { matches(name, it.name) }
    }

    private fun constructors(element: PsiElement, name: String): List<PsiElement> =
        (visible(element) + imported(element.containingFile, name)).filter {
            it is NamedElement && it.name == name && it.declaration.parent.elementType === AnttElements.DATA
        }.distinct()

    /** What the file declares in the blocks around [element]. */
    fun visible(element: PsiElement): List<NamedElement> = buildSet {
        var parent: PsiElement? = element.parent
        while (parent != null) {
            if (parent is SourceFile || parent.elementType in DECLARATIONS) addAll(members(parent, isInside = true))
            if (parent is SourceFile) break
            parent = parent.parent
        }
    }.toList()

    /** What [scope] declares, with the constructors of its types, and what its blocks with no name declare. */
    private fun members(scope: PsiElement, isInside: Boolean): List<NamedElement> =
        if (scope !is SourceFile) findMembers(scope, isInside)
        else CachedValuesManager.getCachedValue(scope) { CachedValueProvider.Result.create(findMembers(scope, true), scope) }

    private fun findMembers(scope: PsiElement, isInside: Boolean): List<NamedElement> = scope.children.flatMap { child ->
        val names = if (child.elementType in DECLARATIONS) declaredNames(child) else return@flatMap emptyList()
        when (child.elementType) {
            AnttElements.DATA -> names + child.children.flatMap(::declaredNames)
            AnttElements.MODULE -> if (names.isEmpty()) members(child, false) else if (isInside) names else emptyList()
            else -> names
        }
    }

    private val DECLARATIONS = setOf(
        AnttElements.SIGNATURE, AnttElements.DATA, AnttElements.RECORD, AnttElements.MODULE, AnttElements.RULESET,
    )

    // Imports

    private fun imports(file: PsiElement): List<PsiElement> = CachedValuesManager.getCachedValue(file) {
        val imports: List<PsiElement> = PsiTreeUtil.findChildrenOfType(file, SourceElement::class.java).filter { it.elementType === AnttElements.IMPORT }
        CachedValueProvider.Result.create(imports, file)
    }

    private fun isFrom(import: PsiElement) = import.node.getChildren(null).any { it.elementType === AnttTokens.KEYWORD && it.text == "from" }

    private fun isItem(element: PsiElement): Boolean {
        if (!isFrom(element.parent)) return false
        return generateSequence(element.prevSibling) { it.prevSibling }.any { it.elementType === AnttTokens.KEYWORD && it.text == "use" }
    }

    /** The path of the module that it names. */
    private fun importPath(import: PsiElement): List<String> =
        import.children.filter { it.elementType === AnttElements.REFERENCE && !isItem(it) }.map { it.text }

    private fun isGlob(import: PsiElement) = import.children.any { it.elementType === AnttElements.REFERENCE && it.text == "*" }

    /** Each name of a `from` line's list, with the name that it gets here. */
    fun importedNames(file: PsiElement): List<Pair<String, PsiElement>> = CachedValuesManager.getCachedValue(file) {
        CachedValueProvider.Result.create(findImportedNames(file), file)
    }

    private fun findImportedNames(file: PsiElement): List<Pair<String, PsiElement>> = imports(file).filter(::isFrom).flatMap { import ->
        import.children.filter { it.elementType === AnttElements.REFERENCE && isItem(it) && PsiTreeUtil.skipWhitespacesForward(it).elementType !== AnttTokens.DOT }
            .map { (alias(it)?.name ?: it.text) to it }
    }

    private fun alias(item: PsiElement): NamedElement? {
        val word = PsiTreeUtil.skipWhitespacesAndCommentsForward(item)
        if (word.elementType !== AnttTokens.KEYWORD || word?.text != "as") return null
        return PsiTreeUtil.skipWhitespacesAndCommentsForward(word) as? NamedElement
    }

    private fun imported(file: PsiElement, name: String): List<PsiElement> {
        val items = importedNames(file).filter { matches(name, it.first) }.map { it.second }
        if (items.isNotEmpty()) return items.flatMap { item -> resolve(item).ifEmpty { listOf(item) } }

        modules(file).firstOrNull { it.first == name }?.let { (_, path, place) -> return moduleFiles(path, place).ifEmpty { listOf(place) } }
        return imports(file).filter { isFrom(it) && isGlob(it) }.flatMap { item(importPath(it), it, name) }
    }

    /** The modules that `use` lines bring, by the names that they get here. */
    private fun modules(file: PsiElement): List<Triple<String, List<String>, PsiElement>> = imports(file).filter { !isFrom(it) }.mapNotNull { import ->
        val path = importPath(import)
        val last = import.children.lastOrNull { it.elementType === AnttElements.REFERENCE } ?: return@mapNotNull null
        Triple(alias(last)?.name ?: path.last(), path, last)
    }

    // Other modules

    private fun item(module: List<String>, item: PsiElement, name: String = item.text): List<PsiElement> {
        moduleFiles(module, item).flatMap { exported(it, name, 0) }.distinct().ifNotEmpty { return it }
        // `from lib.Data use Nat.List` may also name a type's constructor, and what is generated has its code's name
        return generated(module, name, item)
    }

    /** What a module declares or passes on as [name]. */
    fun exported(file: PsiElement, name: String, depth: Int = 0): List<PsiElement> {
        members(file, isInside = true).filter { it.name == name }.ifNotEmpty { return it }
        if (depth > MAX_IMPORTS) return emptyList()
        for (import in imports(file)) {
            if (import.node.firstChildNode.text != "pub") continue
            if (isFrom(import)) {
                val item = import.children.firstOrNull { it.elementType === AnttElements.REFERENCE && isItem(it) && (alias(it)?.name ?: it.text) == name }
                if (item == null && !isGlob(import)) continue
                moduleFiles(importPath(import), import).flatMap { exported(it, item?.text ?: name, depth + 1) }.ifNotEmpty { return it }
            } else {
                val last = import.children.lastOrNull { it.elementType === AnttElements.REFERENCE } ?: continue
                if ((alias(last)?.name ?: last.text) == name) moduleFiles(importPath(import), import).ifNotEmpty { return it }
            }
        }
        return emptyList()
    }

    fun exportedNames(file: PsiElement): List<NamedElement> = members(file, isInside = true)

    /** The files of a module. There are several if several libraries have its name. */
    fun moduleFiles(path: List<String>, from: PsiElement): List<SourceFile> {
        if (path.isEmpty()) return emptyList()
        val manager = from.manager
        fun files(folders: List<VirtualFile>, names: List<String>) = folders
            .mapNotNull { it.findFileByRelativePath(names.ifEmpty { listOf("Lib") }.joinToString("/") + ".antt") }
            .mapNotNull { manager.findFile(it) as? SourceFile }

        val origin = from.containingFile.originalFile.virtualFile
        // A `mod` child of this file, or of one above it
        var folder = origin?.takeIf { it.extension == "antt" }?.let { if (it.name == "Lib.antt") it.parent else it.parent?.findChild(it.nameWithoutExtension) }
        if (folder != null) files(listOf(folder), path).ifNotEmpty { return it }
        folder = origin?.takeIf { it.extension == "antt" }?.parent
        if (folder != null) files(listOf(folder), path).filter { it != from.containingFile }.ifNotEmpty { return it }

        if (path[0] == "Rattle" && path.size > 2) {
            val crates = crates(path[1], from)
            val (root, names) = when {
                path[2] == "specs" && path.getOrNull(3) == "Lemmas" && path.size > 4 ->
                    return files(crates.mapNotNull { it.findChild("lemmas") }, path.drop(4)).ifEmpty { files(crates.mapNotNull { it.findChild("specs") }, path.drop(3)) }
                path[2] == "specs" -> "specs" to path.drop(3)
                path[2] == "crate" && path.getOrNull(3) == "proofs" -> "proofs" to path.drop(4)
                else -> return emptyList()
            }
            return files(crates.mapNotNull { it.findChild(root) }, names)
        }
        val libraries = LibraryIndex.files(path[0], from.project).filter { it.name == "antt-project.json" }
        return files(libraries.mapNotNull { it.parent.findChild("src") }, path.drop(1))
    }

    private fun crates(name: String, from: PsiElement): List<VirtualFile> =
        LibraryIndex.crates(name, from.project)

    /** The code behind a name that a build generates, such as `needs.expr-free-returns-goal` or `types.expr-Expr`. */
    private fun generated(module: List<String>, name: String, from: PsiElement): List<PsiElement> {
        if (module.getOrNull(0) != "Rattle" || module.size < 3 || module[2] == "specs") return emptyList()
        return crates(module[1], from).mapNotNull { codeFor(Crate(it, from.manager), name) }
    }

    private fun codeFor(crate: Crate, name: String): PsiElement? = crate.codeFor(name)
        ?: DeclarationIndex.find(name.substringAfterLast('-'), crate.project, crate.scope)
            .singleOrNull { it.containingFile is RattleFile && it.kind != Kind.FUNCTION && it.kind != Kind.FIELD }

    private fun qualified(element: PsiElement, path: List<String>, name: String): List<PsiElement> {
        val file = element.containingFile
        val isVariable = path[0].isEmpty() || binder(element) { it.name == path[0] } != null
        if (!isVariable) {
            if (file is RattleFile && (path[0] == "specs" || path[0] == "types")) {
                val crate = Crate.of(element) ?: return emptyList()
                if (path[0] == "types") return listOfNotNull(codeFor(crate, name))
                val lib = crate.file("specs/Lib.antt") ?: return emptyList()
                val last = path.drop(1).fold(listOf<PsiElement>(lib)) { found, part ->
                    found.filterIsInstance<SourceFile>().flatMap { exported(it, part).ifEmpty { childModules(it, part) } }
                }
                return last.filterIsInstance<SourceFile>().flatMap { exported(it, name).ifEmpty { childModules(it, name) } }
            }
            val module = modules(file).firstOrNull { it.first == path[0] }?.let { it.second + path.drop(1) } ?: path
            moduleFiles(module, element).flatMap { exported(it, name) }.ifNotEmpty { return it }
            generated(module, name, element).ifNotEmpty { return it }
            moduleFiles(module + name, element).ifNotEmpty { return it }
            // A type's constructor, a record's field, or what a named block declares
            unqualified(element, path[0]).filterIsInstance<NamedElement>()
                .flatMap { owner -> PsiTreeUtil.findChildrenOfType(owner.declaration, NamedElement::class.java) }
                .filter { !it.kind.isLocal && it.name == name }.ifNotEmpty { return it }
        }
        fun List<NamedElement>.fields() = filter { it.declaration.parent.elementType === AnttElements.RECORD }
        PsiTreeUtil.findChildrenOfType(file, NamedElement::class.java).filter { it.name == name }.fields().ifNotEmpty { return it }
        return DeclarationIndex.find(name, element.project, GlobalSearchScope.allScope(element.project)).fields().takeIf { it.size == 1 }.orEmpty()
    }

    private fun childModules(file: SourceFile, name: String): List<PsiElement> {
        val source = file.originalFile.virtualFile ?: return emptyList()
        val folder = if (source.name == "Lib.antt") source.parent else source.parent.findChild(source.nameWithoutExtension)
        return listOfNotNull(folder?.findChild("$name.antt")?.let { file.manager.findFile(it) })
    }

    // Clauses in Rattle

    /** What a clause sees of the code around it. */
    private fun codeInClause(element: PsiElement, name: String): List<PsiElement> {
        if (name == "specs") return listOfNotNull(Crate.of(element)?.file("specs/Lib.antt"))
        var parent = element.parent
        while (parent != null && parent !is SourceFile) {
            clauseNames(parent).firstOrNull { it.name == name }?.let { return listOf(it) }
            parent = parent.parent
        }
        return emptyList()
    }

    fun clauseNames(scope: PsiElement): List<NamedElement> = when (scope.elementType) {
        RattleElements.FUNCTION -> scope.children.flatMap { part ->
            when {
                part is NamedElement -> listOf(part)
                part.elementType === RattleElements.BLOCK && part.firstChild.text == "(" ->
                    part.children.filter { it.elementType === RattleElements.PATTERN }.flatMap { PsiTreeUtil.findChildrenOfType(it, NamedElement::class.java) }
                else -> emptyList()
            }
        }
        RattleElements.STRUCT, RattleElements.VARIANT ->
            scope.children.filter { it.elementType === RattleElements.BLOCK }.flatMap { it.children.filterIsInstance<NamedElement>() }
        RattleElements.TRAIT, RattleElements.IMPL ->
            scope.children.filter { it.elementType === RattleElements.BLOCK }.flatMap { body -> body.children.filterIsInstance<NamedElement>().filter { it.kind == Kind.GHOST } }
        else -> emptyList()
    }

    private const val MAX_IMPORTS = 8
}
