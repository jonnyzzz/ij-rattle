package com.jonnyzzz.rattle.psi

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiPolyVariantReference
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleFile
import com.jonnyzzz.rattle.RattleTokens

internal fun back(element: PsiElement?): PsiElement? = PsiTreeUtil.skipWhitespacesAndCommentsBackward(element)
internal fun next(element: PsiElement?): PsiElement? = PsiTreeUtil.skipWhitespacesAndCommentsForward(element)

/** What an element means, by way of the IDE's cache. */
internal fun targets(mention: PsiElement?): List<PsiElement> =
    (mention?.reference as? PsiPolyVariantReference)?.multiResolve(false).orEmpty().mapNotNull { it.element }

/**
 * Rattle's modules: what each declares, imports and passes on. A module is a file, or a [NamedElement] such as
 * `mod a { .. }`, and `mod a;` stands for its file.
 */
object Modules {
    /** A name that a `use` brings, and the [mention] in it that says what it is, or that a `*` stands behind. */
    private class Import(val name: String, val mention: PsiElement)

    private class Imports(all: List<Import>) {
        val named = all.filter { it.name != "*" }.groupBy({ it.name }, { it.mention })
        val globs = all.filter { it.name == "*" }.map { it.mention }
    }

    /** The module that [element] stands in. */
    fun around(element: PsiElement): PsiElement {
        var parent = element.parent
        while (parent != null && parent !is SourceFile) {
            if (parent.elementType === RattleElements.MODULE) return parent
            parent = parent.parent
        }
        return parent ?: element.containingFile
    }

    /** The file or the braces that hold a module's declarations. */
    private fun body(module: PsiElement): PsiElement? =
        if (module is SourceFile) module else module.children.firstOrNull { it.elementType === RattleElements.BLOCK && it.firstChild.elementType === RattleTokens.LBRACE } ?: file(module)

    /** Whether it is `mod a { .. }`, which has no file. */
    fun isInBraces(module: PsiElement): Boolean = body(module)?.let { it !is SourceFile } ?: false

    /** The file of `mod a;`. */
    fun file(module: PsiElement): RattleFile? {
        val name = (module as? NamedElement)?.name ?: return null
        return child(around(module), name)
    }

    /** A module, a macro and a function may share a name, and what follows it tells which is meant. */
    enum class Use(private val accepts: (PsiElement) -> Boolean) {
        ANY({ true }),
        MACRO({ it.elementType === RattleElements.MACRO }),
        PATH({ it.elementType !== RattleElements.MACRO && it.elementType !== RattleElements.FUNCTION });

        fun among(all: List<PsiElement>): List<PsiElement> = all.filter(accepts)

        companion object {
            fun of(element: PsiElement): Use {
                val after = next(element)
                return when {
                    after.elementType === RattleTokens.BANG -> MACRO
                    // Not in `size_of::<u8>`
                    after?.text == "::" && next(after)?.text != "<" -> PATH
                    else -> ANY
                }
            }
        }
    }

    /**
     * One look for a name. Modules may import from each other, and in circles, so it asks each of them once for a name:
     * a question that is still open has no answer yet.
     */
    private class Search {
        val answers = mutableMapOf<Triple<PsiElement, String, Use>, List<PsiElement>>()
    }

    /** What [module] has as [name]. */
    fun find(module: PsiElement, name: String, use: Use = Use.ANY): List<PsiElement> = Search().find(module, name, use)

    /** What the `use` lines of a file or a block bring as [name]. */
    fun imported(body: PsiElement, name: String, use: Use = Use.ANY): List<PsiElement> = Search().imported(body, name, use)

    /** What a name in a `use` means, or any path of modules. */
    fun meaning(mention: PsiElement): List<PsiElement> = Search().meaning(mention, Use.of(mention))

    private fun Search.find(module: PsiElement, name: String, use: Use): List<PsiElement> {
        val body = body(module) ?: return emptyList()
        val question = Triple(body, name, use)
        answers[question]?.let { return it }
        ProgressManager.checkCanceled()
        answers[question] = emptyList()
        val found = use.among(declared(body)[name].orEmpty())
            .ifEmpty { imported(body, name, use) }.ifEmpty { use.among(listOfNotNull(child(module, name))) }
        answers[question] = found
        return found
    }

    private fun Search.imported(body: PsiElement, name: String, use: Use): List<PsiElement> {
        val imports = imports(body)
        imports.named[name].orEmpty().flatMap { meaning(it, use) }.distinct().let { if (it.isNotEmpty()) return it }
        for (glob in imports.globs) {
            for (target in meaning(glob, Use.PATH)) member(target, name, use).let { if (it.isNotEmpty()) return it }
        }
        return emptyList()
    }

    private fun Search.member(owner: PsiElement, name: String, use: Use): List<PsiElement> =
        if (owner is SourceFile || owner.elementType === RattleElements.MODULE) find(owner, name, use) else use.among(membersIn(owner, name))

    private fun Search.meaning(mention: PsiElement, use: Use): List<PsiElement> {
        keyword(mention)?.let { return listOf(it) }
        val name = mention.text.removePrefix("r#")
        val qualifier = qualifier(mention)
        if (qualifier != null) return meaning(qualifier, Use.PATH).flatMap { member(it, name, use) }.distinct()
        if (isFromCrate(mention)) return crates(name, mention)
        // A line such as `use log::log` doesn't answer what its own `log::` is, and then it is the crate
        return find(around(mention), name, use).ifEmpty { crates(name, mention) }
    }

    /** Whether this is the `a` of `::a::b`, which is a crate even where a module has that name. */
    fun isFromCrate(mention: PsiElement): Boolean {
        val sign = back(mention)?.takeIf { it.text == "::" } ?: return false
        val before = back(sign)
        return before !is ReferenceElement && before?.text != ">" && before?.text != ">>" && before?.text !in PATH_WORDS
    }

    fun isImported(body: PsiElement, name: String): Boolean = name in imports(body).named

    /** The module that `crate`, `self` or `super` means. */
    fun keyword(element: PsiElement): PsiElement? = when (element.text) {
        "crate" -> root(element.containingFile)
        "self" -> around(element)
        "super" -> {
            // `super::super` is one further
            val before = back(element)?.takeIf { it.text == "::" }?.let(::back)
            parent(if (before?.text == "super") keyword(before) ?: around(element) else around(element))
        }
        else -> null
    }

    private fun declared(body: PsiElement): Map<String, List<NamedElement>> = CachedValuesManager.getCachedValue(body) {
        // Those in `extern "C" { .. }` or `thread_local! { .. }` count too
        val names = body.children.flatMap { child ->
            if (child is NamedElement) listOf(child)
            else if (child.elementType === RattleElements.BLOCK) child.children.filterIsInstance<NamedElement>().filter { !it.kind.isLocal }
            else emptyList()
        }
        CachedValueProvider.Result.create(names.filter { it.name != null }.groupBy { it.name!! }, body.containingFile)
    }

    private fun imports(body: PsiElement): Imports = CachedValuesManager.getCachedValue(body) {
        val found = mutableListOf<Import>()
        fun read(parent: PsiElement) {
            for (child in generateSequence(parent.firstChild) { it.nextSibling }) {
                val before = back(child)
                when {
                    child.elementType === RattleElements.BLOCK -> read(child)
                    child is ReferenceElement -> if (next(child)?.text != "::" && before?.text != "as") found.add(Import(alias(child) ?: child.text.removePrefix("r#"), child))
                    child.text == "*" && before?.text == "::" -> qualifier(child)?.let { found.add(Import("*", it)) }
                    // `a::{self, b}`
                    child.text == "self" && before?.text != "::" -> qualifier(child)?.let { found.add(Import(alias(child) ?: it.text, it)) }
                }
            }
        }
        body.children.filter { it.elementType === RattleElements.USE }.forEach(::read)
        CachedValueProvider.Result.create(Imports(found), body.containingFile)
    }

    private fun alias(mention: PsiElement): String? = next(mention)?.takeIf { it.text == "as" }?.let { next(it)?.text }

    /** What stands in front of the `::` before [element], or before the braces around it in a `use`. */
    fun qualifier(element: PsiElement): PsiElement? {
        val sign = back(element)
        if (sign?.text == "::") {
            val before = back(sign) ?: return null
            if (before.text != ">" && before.text != ">>") return before.takeIf { it is ReferenceElement || it.elementType === RattleTokens.KEYWORD && it.text in PATH_WORDS }
            return behindArguments(before)
        }
        val block = element.parent
        if (block.elementType !== RattleElements.BLOCK || sign?.text == "as" || PsiTreeUtil.findFirstParent(block) { it.elementType === RattleElements.USE } == null) return null
        return qualifier(block)
    }

    /** The `Vec` of `Vec::<u8>`, `Vec<u8>` or `<Vec<u8>>`, or the `Trait` of `<A as Trait>`, given the last `>`. */
    fun behindArguments(end: PsiElement): PsiElement? {
        val start = argumentsStart(end) ?: return null
        val before = back(start)
        if (before is ReferenceElement) return before
        if (before?.text == "::") return back(before) as? ReferenceElement
        var found: PsiElement? = null
        var angles = 0
        for (part in generateSequence(start.nextSibling) { it.nextSibling }.takeWhile { it !== end }) {
            if (part.elementType === RattleTokens.OPERATOR && part.text == "<") angles++
            if (part.elementType === RattleTokens.OPERATOR && (part.text == ">" || part.text == ">>")) angles -= part.text.length
            if (part is ReferenceElement && angles == 0) found = part
        }
        return found
    }

    /** The `<` that belongs to the last `>` of [end]. */
    fun argumentsStart(end: PsiElement): PsiElement? {
        var angles = 0
        var part: PsiElement? = end
        while (part != null) {
            if (part.elementType === RattleTokens.OPERATOR) when (part.text) {
                ">" -> angles++
                ">>" -> angles += 2
                "<" -> if (--angles == 0) return part
            }
            if (part.elementType === RattleTokens.SEMICOLON) return null
            part = part.prevSibling
        }
        return null
    }

    /** The declarations of that name right in a type or a trait. */
    fun membersIn(type: PsiElement, name: String): List<NamedElement> = membersIn(type).filter { it.name == name }

    fun membersIn(type: PsiElement): List<NamedElement> =
        type.children.filter { it.elementType === RattleElements.BLOCK }.flatMap { it.children.asIterable() }.filterIsInstance<NamedElement>().filter { !it.kind.isLocal }

    /** All that [module] declares, and passes on with `pub use`. */
    fun members(module: PsiElement): List<NamedElement> = members(module, mutableSetOf())

    private fun members(module: PsiElement, seen: MutableSet<PsiElement>): List<NamedElement> {
        val body = body(module) ?: return emptyList()
        if (!seen.add(body)) return emptyList()
        fun isPassedOn(mention: PsiElement) = PsiTreeUtil.findFirstParent(mention) { it.elementType === RattleElements.USE }?.text?.startsWith("pub") == true
        val imports = imports(body)
        return declared(body).values.flatten() +
            imports.named.values.flatten().filter(::isPassedOn).flatMap(::meaning).filterIsInstance<NamedElement>() +
            imports.globs.filter(::isPassedOn).flatMap(::meaning).flatMap { if (it is SourceFile || it.elementType === RattleElements.MODULE) members(it, seen) else membersIn(it) }
    }

    // Files

    /** Where a file is in its crate: the names of the modules down to it. A test may be a file with no crate. */
    private class Position(val folder: VirtualFile?, val names: List<String>)

    private fun position(file: PsiElement): Position? {
        val source = file.containingFile.originalFile.virtualFile ?: return null
        val stem = source.nameWithoutExtension
        val crate = Crate.of(file)
        val folder = crate?.folders?.mapNotNull { it.findChild("src") }?.firstOrNull { VfsUtilCore.isAncestor(it, source, true) }
            ?: return Position(source.parent, listOf(stem))
        val path = VfsUtilCore.getRelativePath(source.parent, folder, '/').orEmpty().split('/').filter { it.isNotEmpty() }
        return Position(crate.folder.findChild("src") ?: folder, if (path.isEmpty() && stem in ROOTS) path else path + stem)
    }

    private fun module(folder: VirtualFile?, names: List<String>, from: PsiElement): RattleFile? {
        val paths = if (names.isEmpty()) ROOTS.map { "$it.rt" } else listOf(names.joinToString("/") + ".rt")
        return paths.firstNotNullOfOrNull { folder?.findFileByRelativePath(it) }?.let { from.manager.findFile(it) as? RattleFile }
    }

    private fun root(file: PsiElement): PsiElement {
        val position = position(file) ?: return file.containingFile
        // A program and a library may share the folder
        if (position.names.isEmpty()) return file.containingFile
        return module(position.folder, emptyList(), file) ?: file.containingFile
    }

    private fun parent(module: PsiElement): PsiElement {
        if (module !is SourceFile) return around(module)
        val position = position(module) ?: return module
        if (position.names.isEmpty()) return module
        return module(position.folder, position.names.dropLast(1), module) ?: module
    }

    /** The `mod a;` that [file] belongs to, which may stand in the braces of another module. A crate's root has none. */
    fun declaration(file: RattleFile): NamedElement? {
        val position = position(file) ?: return null
        for (known in position.names.indices.reversed()) {
            var module: PsiElement = module(position.folder, position.names.take(known), file) ?: continue
            for (name in position.names.drop(known)) {
                module = body(module)?.let(::declared)?.get(name)?.firstOrNull { it.elementType === RattleElements.MODULE } ?: return null
            }
            return (module as? NamedElement)?.takeIf { !isInBraces(it) && file(it) == file }
        }
        return null
    }

    private fun child(module: PsiElement, name: String): RattleFile? {
        val inline = generateSequence(module) { if (it is SourceFile) null else around(it) }.filterIsInstance<NamedElement>().mapNotNull { it.name }.toList().asReversed()
        val position = position(module) ?: return null
        return module(position.folder, position.names + inline + name, module)
            // A program of one file has its modules next to it
            ?: if (position.names.size == 1) module(position.folder, inline + name, module)?.takeIf { it != module.containingFile } else null
    }

    /** The root module of each crate of that name that is nearest to [from]. */
    fun crates(name: String, from: PsiElement): List<RattleFile> =
        LibraryIndex.crates(name, from).mapNotNull { module(it.findChild("src"), emptyList(), from) }

    private val ROOTS = listOf("lib", "main")
    private val PATH_WORDS = setOf("crate", "self", "super", "Self")
}
