package com.jonnyzzz.rattle.psi

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementResolveResult
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiPolyVariantReferenceBase
import com.intellij.psi.ResolveResult
import com.intellij.psi.impl.source.resolve.ResolveCache
import com.intellij.psi.search.FilenameIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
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
    // The IDE's cache, and its guard against endless recursion, find a mention's earlier reference by these
    override fun equals(other: Any?): Boolean = other is AnttReference && other.element == element
    override fun hashCode(): Int = element.hashCode()

    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> =
        ResolveCache.getInstance(element.project).resolveWithCaching(this, { reference, _ ->
            PsiElementResolveResult.createResults(AnttScope.resolve(reference.element))
        }, true, incompleteCode)

    // Navigation follows an import, but renaming its alias must find the local spelling.
    override fun isReferenceTo(target: PsiElement): Boolean =
        if (target is NamedElement && target.kind == Kind.ANTT_ALIAS) target in AnttScope.resolve(element, true)
        else super.isReferenceTo(target)

    override fun handleElementRename(newElementName: String): PsiElement {
        replaceName(element.firstChild, newElementName)
        return element
    }
}

object AnttScope {
    /** Whether [name], as code has it, means what is declared as [declared]: `+` is a part of `◌+◌`. */
    fun matches(name: String, declared: String?): Boolean =
        name == declared || declared != null && '◌' in declared && declared.split('◌').any { it.isNotEmpty() && (it == name || it == name.trim('◌')) }

    fun resolve(element: PsiElement, preferAlias: Boolean = false): List<PsiElement> {
        val name = element.text.removeSurrounding("«", "»")
        if (element.elementType === AnttElements.BINDER) return defined(element, name).ifEmpty { constructors(element, name) }

        val path = path(element)
        val import = PsiTreeUtil.findFirstParent(element) { it.elementType === AnttElements.IMPORT }
        // `use needs {ℓ}` mentions a variable
        if (import != null && element.parent == import) {
            val isItem = isItem(element)
            val module = if (isItem) importPath(import) + path else path
            // A name in a list may be a path itself, as in `from lib.Data use Nat.ℕ`
            return if (isItem) item(module, element) else moduleFiles(module + name, element)
        }
        if (path.isEmpty() && isFieldOfLiteral(element)) return fields(element, name)
        return if (path.isEmpty()) unqualified(element, name, preferAlias) else qualified(element, path, name)
    }

    /** The names in front of it, with dots between: `a`, `b` for the `c` of `a.b.c`. */
    private fun path(element: PsiElement): List<String> {
        val path = ArrayDeque<String>()
        var dot = element.prevSibling
        while (dot.elementType === AnttTokens.DOT && path.size < MAX_PATH) {
            val before = dot.prevSibling
            if (before.elementType !== AnttElements.REFERENCE) return if (before == null) path else listOf("") + path
            path.addFirst(before.text)
            dot = before.prevSibling
        }
        return path
    }

    /** The `old` of `record { old = a }`. */
    private fun isFieldOfLiteral(element: PsiElement): Boolean {
        if (PsiTreeUtil.skipWhitespacesAndCommentsForward(element)?.text != "=" || element.parent.elementType !== AnttElements.BLOCK) return false
        return PsiTreeUtil.skipWhitespacesAndCommentsBackward(element.parent)?.text == "record"
    }

    // Names in scope

    fun unqualified(element: PsiElement, name: String, preferAlias: Boolean = false): List<PsiElement> {
        binder(element) { it.name == name }?.let { return listOf(it) }
        scopes(element).flatMap { named(it)[name.trim('◌')].orEmpty() }.distinct().ifNotEmpty { return it }
        imported(element.containingFile, name, preferAlias).ifNotEmpty { return it }
        if (element.containingFile !is RattleFile) return emptyList()
        return codeInClause(element, name).ifEmpty { moduleFiles(PRELUDE, element).flatMap { exported(it, name) } }
    }

    private inline fun <T> List<T>.ifNotEmpty(use: (List<T>) -> Unit) {
        if (isNotEmpty()) use(this)
    }

    /** The variable that a name stands for, or that it binds. */
    fun variable(element: PsiElement): NamedElement? {
        if (element.elementType === AnttElements.BINDER) return (element as NamedElement).takeIf { !isMention(it) }
        if (element.prevSibling.elementType === AnttTokens.DOT || element.parent.elementType === AnttElements.IMPORT) return null
        val name = element.text
        return binder(element) { it.name == name }
            ?: if (element.containingFile is RattleFile) codeInClause(element, name).firstOrNull() as? NamedElement else null
    }

    /** The nearest variable around [element] that [accepts] takes. */
    fun binder(element: PsiElement, accepts: (NamedElement) -> Boolean): NamedElement? {
        var parent: PsiElement = element
        while (parent !is SourceFile) {
            val owner = parent.parent ?: return null
            for (sibling in scopesBefore(parent)) {
                boundIn(sibling, owner).lastOrNull { accepts(it) && !isMention(it) }?.let { return it }
            }
            parent = owner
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
        (scopes(element).flatMap { named(it)[name].orEmpty() } + imported(element.containingFile, name)).filter {
            it is NamedElement && it.name == name && it.declaration.parent.elementType === AnttElements.DATA
        }.distinct()

    /** What the file declares in the blocks around [element]. */
    fun visible(element: PsiElement): List<NamedElement> = scopes(element).flatMap { members(it) }.distinct()

    private fun scopes(element: PsiElement): List<PsiElement> =
        generateSequence(element.parent) { if (it is SourceFile) null else it.parent }.filter { it is SourceFile || it.elementType in DECLARATIONS }.toList()

    /** What [scope] declares, with the constructors of its types, and what its blocks with no name declare. */
    private fun members(scope: PsiElement): List<NamedElement> = CachedValuesManager.getCachedValue(scope) {
        CachedValueProvider.Result.create(findMembers(scope, true), scope.containingFile)
    }

    /** The members of [scope] by their names, and also by the parts of an operator's name. */
    private fun named(scope: PsiElement): Map<String, List<NamedElement>> = CachedValuesManager.getCachedValue(scope) {
        val names = members(scope).flatMap { member -> parts(member.name.orEmpty()).map { it to member } }.groupBy({ it.first }, { it.second })
        CachedValueProvider.Result.create(names, scope.containingFile)
    }

    /** All that [matches] takes for the name. */
    private fun parts(name: String): Set<String> = name.split('◌').filterTo(mutableSetOf(name, name.trim('◌'))) { it.isNotEmpty() }

    private fun findMembers(scope: PsiElement, isInside: Boolean): List<NamedElement> = scope.children.flatMap { child ->
        val names = if (child.elementType in DECLARATIONS) declaredNames(child) else return@flatMap emptyList()
        when (child.elementType) {
            AnttElements.DATA -> names + child.children.flatMap(::declaredNames)
            AnttElements.MODULE -> if (names.isEmpty()) findMembers(child, false) else if (isInside) names else emptyList()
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

    /** What a line imports, read once, since a line may have a thousand names. */
    private class Import(line: PsiElement) {
        val isFrom: Boolean
        /** Also in `unfoldable pub from`. */
        val isPublic = generateSequence(line.firstChild) { it.nextSibling }.takeWhile { it.text != "from" && it.text != "use" }.any { it.text == "pub" }
        /** The module that it names. */
        val path = mutableListOf<String>()
        /** The names behind the `use` of a `from` line. */
        val items = LinkedHashSet<PsiElement>()
        val isGlob: Boolean

        init {
            var from = false
            var use = false
            for (child in generateSequence(line.firstChild) { it.nextSibling }) {
                if (child.elementType === AnttTokens.KEYWORD) {
                    if (child.text == "from") from = true
                    if (child.text == "use") use = true
                }
                if (child.elementType !== AnttElements.REFERENCE) continue
                if (from && use) items.add(child) else path.add(child.text)
            }
            isFrom = from
            isGlob = (items.lastOrNull()?.text ?: path.lastOrNull()) == "*" || items.any { it.text == "*" }
        }

        /** By the names that they get here. */
        val byName: Map<String, PsiElement> by lazy {
            buildMap { for (item in items) for (part in parts(alias(item)?.name ?: item.text)) putIfAbsent(part, item) }
        }
    }

    private fun import(line: PsiElement): Import = CachedValuesManager.getCachedValue(line) {
        CachedValueProvider.Result.create(Import(line), line.containingFile)
    }

    private fun isFrom(import: PsiElement) = import(import).isFrom

    private fun isItem(element: PsiElement): Boolean = element in import(element.parent).items

    private fun importPath(import: PsiElement): List<String> = import(import).path

    private fun isGlob(import: PsiElement) = import(import).isGlob

    /** Each name of a `from` line's list, with the name that it gets here. */
    fun importedNames(file: PsiElement): List<Pair<String, PsiElement>> = CachedValuesManager.getCachedValue(file) {
        CachedValueProvider.Result.create(findImportedNames(file), file)
    }

    private fun itemsByName(file: PsiElement): Map<String, List<PsiElement>> = CachedValuesManager.getCachedValue(file) {
        val items = importedNames(file).flatMap { (name, item) -> parts(name).map { it to item } }.groupBy({ it.first }, { it.second })
        CachedValueProvider.Result.create(items, file)
    }

    /** By way of the IDE's cache, since each use of a name asks for what its import means. */
    private fun targets(item: PsiElement): List<PsiElement> =
        (item.reference as? AnttReference)?.multiResolve(false).orEmpty().mapNotNull { it.element }

    private fun findImportedNames(file: PsiElement): List<Pair<String, PsiElement>> = imports(file).filter(::isFrom).flatMap { import ->
        import.children.filter { it.elementType === AnttElements.REFERENCE && isItem(it) && PsiTreeUtil.skipWhitespacesForward(it).elementType !== AnttTokens.DOT }
            .map { (alias(it)?.name ?: it.text) to it }
    }

    private fun alias(item: PsiElement): NamedElement? {
        val word = PsiTreeUtil.skipWhitespacesAndCommentsForward(item)
        if (word.elementType !== AnttTokens.KEYWORD || word?.text != "as") return null
        return PsiTreeUtil.skipWhitespacesAndCommentsForward(word) as? NamedElement
    }

    private fun imported(file: PsiElement, name: String, preferAlias: Boolean = false): List<PsiElement> {
        val items = itemsByName(file)[name.trim('◌')].orEmpty()
        if (items.isNotEmpty()) return items.flatMap { item ->
            if (preferAlias) alias(item)?.let { return@flatMap listOf(it) }
            targets(item).ifEmpty { listOf(item) }
        }

        modules(file).firstOrNull { it.first == name }?.let { (_, path, place) ->
            if (preferAlias) alias(place)?.let { return listOf(it) }
            return moduleFiles(path, place).ifEmpty { listOf(place) }
        }
        return imports(file).filter { isFrom(it) && isGlob(it) }.flatMap { item(importPath(it), it, name) }
    }

    /** The modules that `use` lines bring, by the names that they get here. */
    private fun modules(file: PsiElement): List<Triple<String, List<String>, PsiElement>> = CachedValuesManager.getCachedValue(file) {
        CachedValueProvider.Result.create(findModules(file), file)
    }

    private fun findModules(file: PsiElement): List<Triple<String, List<String>, PsiElement>> = imports(file).filter { !isFrom(it) }.mapNotNull { import ->
        val path = importPath(import)
        val last = import.children.lastOrNull { it.elementType === AnttElements.REFERENCE } ?: return@mapNotNull null
        Triple(alias(last)?.name ?: path.last(), path, last)
    }

    // Other modules

    private fun item(module: List<String>, item: PsiElement, name: String = item.text): List<PsiElement> {
        moduleFiles(module, item).flatMap { exported(it, name) }.distinct().ifNotEmpty { return it }
        // `from lib.Data use Nat.List` may also name a type's constructor, and what is generated has its code's name
        return generated(module, name, item)
    }

    /** What a module declares or passes on as [name]. Modules may pass on each other's names, so each is [asked] once for a name. */
    fun exported(file: PsiElement, name: String, asked: MutableSet<Pair<PsiElement, String>> = mutableSetOf()): List<PsiElement> {
        if (!asked.add(file to name)) return emptyList()
        named(file)[name].orEmpty().filter { matches(name, it.name) }.ifNotEmpty { return it }
        // A type and the module with its lemmas may share a name, as `Perm` in `std.List`. The type comes first, wherever its line is
        val (names, modules) = imports(file).partition(::isFrom)
        for (line in names + modules) {
            ProgressManager.checkCanceled()
            val import = import(line)
            if (!import.isPublic) continue
            if (import.isFrom) {
                val item = import.byName[name]
                if (item == null && !import.isGlob) continue
                moduleFiles(import.path, line).flatMap { exported(it, item?.text ?: name, asked) }.ifNotEmpty { return it }
            } else {
                if (moduleName(line) == name) moduleFiles(import.path, line).ifNotEmpty { return it }
            }
        }
        return emptyList()
    }

    fun exportedNames(file: PsiElement): List<NamedElement> = members(file)

    /** The file of a module's name: its own for `mod a … where` with nothing below it, or that of the child `mod a`. A block has none. */
    fun moduleFile(name: NamedElement): SourceFile? {
        val module = name.parent.takeIf { it.elementType === AnttElements.MODULE } ?: return null
        val file = module.containingFile as? SourceFile ?: return null
        if (module.children.any { it is SourceElement && it.elementType in DECLARATIONS }) return null
        if (generateSequence(module.firstChild) { it.nextSibling }.any { it.text == "where" }) return file.takeIf { stem(it) == name.name }
        val folder = if (stem(file) == ROOT) file.containingDirectory else file.containingDirectory?.findSubdirectory(stem(file))
        return folder?.findFile("${name.name}.antt") as? SourceFile
    }

    /** The names that a file has in its parent's `mod a`, and in its own `mod a … where`. */
    fun moduleNames(file: SourceFile): List<NamedElement> {
        val folder = file.containingDirectory ?: return emptyList()
        if (stem(file) == ROOT) return emptyList()
        return listOfNotNull(folder.findFile("$ROOT.antt"), folder.parentDirectory?.findFile("${folder.name}.antt"), file)
            .flatMap { it.children.asIterable() }.filter { it.elementType === AnttElements.MODULE }
            .flatMap(::declaredNames).filter { moduleFile(it) == file }
    }

    private fun stem(file: PsiFile) = file.name.removeSuffix(".antt")

    /** The files of a module. There are several if several libraries have its name. */
    fun moduleFiles(path: List<String>, from: PsiElement): List<SourceFile> = moduleFiles(path, from, emptySet())

    /** [asked] has the paths that led here, since modules may pass on each other. */
    private fun moduleFiles(path: List<String>, from: PsiElement, asked: Set<List<String>>): List<SourceFile> {
        if (path.isEmpty()) return emptyList()
        val manager = from.manager
        fun files(folders: List<VirtualFile>, names: List<String>) = folders
            .mapNotNull { it.findFileByRelativePath(names.ifEmpty { listOf(ROOT) }.joinToString("/") + ".antt") }
            .mapNotNull { manager.findFile(it) as? SourceFile }

        val origin = from.containingFile.originalFile.virtualFile
        // A `mod` child of this file, or of one above it
        var folder = origin?.takeIf { it.extension == "antt" }?.let { if (it.name == "Lib.antt") it.parent else it.parent?.findChild(it.nameWithoutExtension) }
        if (folder != null) files(listOf(folder), path).ifNotEmpty { return it }
        folder = origin?.takeIf { it.extension == "antt" }?.parent
        if (folder != null) files(listOf(folder), path).filter { it != from.containingFile }.ifNotEmpty { return it }

        if (path[0] == "Prim" && path.size > 2) {
            // The checker has these itself
            val end = NATIVE + path.drop(2).joinToString("/") + ".antt"
            return FilenameIndex.getVirtualFilesByName(path.last() + ".antt", GlobalSearchScope.allScope(from.project))
                .filter { it.path.endsWith(end) }.mapNotNull { manager.findFile(it) as? SourceFile }
        }
        if (path[0] == "Rattle" && path.size > 1) {
            if (path.size == 2 || path.size == 3 && path[2] == "crate") return Modules.crates(path[1], from)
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
        return files(libraries.mapNotNull { it.parent.findChild("src") }, path.drop(1)).ifEmpty { passedOn(path, from, asked) }
    }

    /** The files of `lib.List.Perm`, if `lib.List` has a line such as `pub use lib.List.Defs.Perm`. */
    private fun passedOn(path: List<String>, from: PsiElement, asked: Set<List<String>>): List<SourceFile> {
        if (path.size < 3 || path in asked || asked.size >= MAX_PATH) return emptyList()
        val next = asked + setOf(path)
        return moduleFiles(path.dropLast(1), from, next).flatMap { file ->
            imports(file).filter { import(it).isPublic && !isFrom(it) && moduleName(it) == path.last() }.flatMap { moduleFiles(importPath(it), it, next) }
        }.distinct()
    }

    /** The name that the module of a `use` line gets there. */
    private fun moduleName(line: PsiElement): String? = line.children.lastOrNull { it.elementType === AnttElements.REFERENCE }?.let { alias(it)?.name ?: it.text }

    private fun crates(name: String, from: PsiElement): List<VirtualFile> =
        LibraryIndex.crates(name, from)

    /** The code behind a name that a build generates, such as `needs.expr-free-returns-goal` or `types.expr-Expr`. */
    private fun generated(module: List<String>, name: String, from: PsiElement): List<PsiElement> {
        if (module.getOrNull(0) != "Rattle" || module.size < 3 || module[2] == "specs") return emptyList()
        return crates(module[1], from).mapNotNull { codeFor(Crate(it, from.manager), name) }
    }

    private fun codeFor(crate: Crate, name: String): PsiElement? = crate.codeFor(name)
        ?: DeclarationIndex.places(name.substringAfterLast('-'), crate.scope) {
            it.declaration.kind != Kind.ANTT_NAME && it.declaration.kind != Kind.FUNCTION && it.declaration.kind != Kind.FIELD
        }.singleOrNull()?.element(crate.manager)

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
        goal(element, path, name)?.let { return listOf(it) }
        return fields(element, name)
    }

    /** The fields of that name, of the file's own records, or else of those that it imports, or else of the only one that has it. */
    private fun fields(element: PsiElement, name: String): List<PsiElement> {
        val file = element.containingFile
        ownFields(file)[name]?.let { return it }
        importedFields(file)[name]?.let { return it }
        return DeclarationIndex.places(name, GlobalSearchScope.allScope(element.project)) { it.declaration.kind == Kind.ANTT_NAME && it.declaration.isField }
            .singleOrNull()?.element(element.manager).let(::listOfNotNull)
    }

    private fun ownFields(file: PsiElement): Map<String, List<NamedElement>> = CachedValuesManager.getCachedValue(file) {
        val records = PsiTreeUtil.findChildrenOfType(file, SourceElement::class.java).filter { it.elementType === AnttElements.RECORD }
        CachedValueProvider.Result.create(records.flatMap(::fieldsOf).groupBy { it.name.orEmpty() }, file)
    }

    private fun importedFields(file: PsiElement): Map<String, List<NamedElement>> = CachedValuesManager.getCachedValue(file) {
        val records = importedNames(file).flatMap { targets(it.second) }.filterIsInstance<NamedElement>().map { it.declaration }
            .filter { it.elementType === AnttElements.RECORD }.distinct()
        CachedValueProvider.Result.create(records.flatMap(::fieldsOf).groupBy { it.name.orEmpty() }, PsiModificationTracker.MODIFICATION_COUNT)
    }

    private fun fieldsOf(record: PsiElement) = record.children.flatMap(::declaredNames)

    /**
     * What a goal's argument has, in the code that the goal is about: `it.args.size` is the function's parameter, and
     * `it.half` and `it.if-half-eq0` are about its variable `half`.
     */
    private fun goal(element: PsiElement, path: List<String>, name: String): PsiElement? {
        if (path[0].isEmpty() || path.size > 2 || path.size == 2 && path[1] != "args") return null
        val clause = PsiTreeUtil.findFirstParent(element) { it.elementType === AnttElements.CLAUSE && it.parent.elementType === AnttElements.SIGNATURE } ?: return null
        val goal = declaredNames(clause.parent).firstOrNull()?.name?.takeIf { '-' in it } ?: return null
        val function = Crate.of(element)?.codeFor(goal)?.takeIf { it.kind == Kind.FUNCTION } ?: return null
        if (path.size == 2) return clauseNames(function).firstOrNull { it.name == name }
        if (name == "args") return function

        val variables = PsiTreeUtil.findChildrenOfType(function, NamedElement::class.java)
        val words = listOf(name) + name.split('-')
        return words.firstNotNullOfOrNull { word -> variables.firstOrNull { it.name == word } }
            ?: words.firstNotNullOfOrNull { word -> PsiTreeUtil.findChildrenOfType(function, ReferenceElement::class.java).firstOrNull { it.elementType === RattleElements.REFERENCE && it.text == word } }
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
        // `F-Fn` is what the bound `F: Fn()` gives
        val names = setOf(name, name.substringBefore('-'))
        RattleScope.variables(element).firstOrNull { it.name in names }?.let { return listOf(it) }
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

    /** The file that a library or a crate's folder starts with. */
    private const val ROOT = "Lib"
    private const val MAX_PATH = 50

    /** Every clause has what it declares and passes on. */
    private val PRELUDE = listOf("RattleGenerated", "Prelude")
    private const val NATIVE = "/antt-native/modules/"
}
