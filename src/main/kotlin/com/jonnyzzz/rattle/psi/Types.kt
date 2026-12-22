package com.jonnyzzz.rattle.psi

import com.intellij.psi.PsiElement
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleTokens

/**
 * A type as far as the code says it: by an annotation, a constructor, or what a function returns.
 *
 * @property mention the last name of its path, or nothing for a slice, a text, or what `Self` means
 */
class RattleType(val name: String, val mention: PsiElement?, internal val arguments: PsiElement? = null) {
    /** The `u8` of `Vec<u8>`, or the one at [index] of `(A, B)`. */
    fun argument(index: Int = 0): RattleType? = Types.at(Types.parts(arguments).getOrNull(index))

    companion object {
        const val SLICE = "[]"
        const val TEXT = "str"
        const val TUPLE = "()"
        const val RANGE = "Range"
    }
}

/** Finds the type of the code in front of a `.`, where that takes no inference. */
object Types {
    /** The type that is written from [first] on. */
    fun at(first: PsiElement?): RattleType? {
        var part = first
        while (part != null) {
            val type = part.elementType
            when {
                type === RattleElements.BLOCK -> return when (part.firstChild.text) {
                    "[" -> RattleType(RattleType.SLICE, null, next(part.firstChild))
                    "(" -> RattleType(RattleType.TUPLE, null, next(part.firstChild))
                    else -> null
                }
                part is ReferenceElement -> {
                    val sign = next(part)
                    if (sign?.text != "::") return RattleType(part.text, part, sign?.takeIf { it.text == "<" }?.let(::next))
                    part = next(sign)
                    continue
                }
                part.text == "Self" -> return own(part)
                type === RattleTokens.OPERATOR && part.text in setOf("&", "&&", "*") || type === RattleTokens.LIFETIME ||
                    type === RattleTokens.KEYWORD && part.text in setOf("mut", "const", "dyn", "impl") -> {}
                else -> return null
            }
            part = next(part)
        }
        return null
    }

    /** Where each part of a list starts, such as `A` and `B` in `A, B)`, given its first. */
    fun parts(first: PsiElement?): List<PsiElement> {
        val parts = mutableListOf<PsiElement>()
        var angles = 0
        var isStart = true
        for (part in generateSequence(first) { next(it) }) {
            val text = if (part.firstChild == null) part.text else ""
            if (text == ")" || text == "]" || text == "}" || text == ">" && angles == 0) break
            if (isStart) parts.add(part)
            isStart = text == "," && angles == 0
            if (text == "<") angles++
            if (text == ">" || text == ">>") angles -= text.length
            if (angles < 0) break
        }
        return parts
    }

    /** What `Self` means at [element]. */
    fun own(element: PsiElement): RattleType? {
        var parent = element.parent
        while (parent != null && parent !is SourceFile) {
            if (parent.elementType === RattleElements.IMPL) return implementedType(parent)?.let { name -> RattleType(name, implementedMention(parent)) }
            if (parent is NamedElement && parent.kind in TYPES) return RattleType(parent.name ?: return null, parent)
            parent = parent.parent
        }
        return null
    }

    /** The type of the expression that ends with [last]. */
    fun of(last: PsiElement?, depth: Int = 0): RattleType? {
        if (last == null || depth > MAX_DEPTH) return null
        val before = back(last)
        return when {
            last is ReferenceElement -> targets(last).singleOrNull()?.let { ofDeclaration(it, depth) }
            last.elementType === RattleTokens.KEYWORD && last.text == "self" -> own(last)
            last.elementType === RattleTokens.STRING -> RattleType(RattleType.TEXT, null)
            last.elementType === RattleTokens.OPERATOR && last.text == "?" -> of(before, depth + 1)?.takeIf { it.name in WRAPPERS }?.argument()
            // `a.0`
            last.elementType === RattleTokens.NUMBER && before.elementType === RattleTokens.DOT -> of(back(before), depth + 1)?.let { type ->
                inside(type).firstNotNullOfOrNull { part(it, last.text.toIntOrNull() ?: return null) }
            }
            last.elementType === RattleElements.BLOCK -> when (last.firstChild.text) {
                "[" -> when {
                    before?.text == "!" -> RattleType("Vec", null)
                    before == null || before.elementType === RattleTokens.OPERATOR || before.elementType === RattleTokens.COMMA || before.text == "(" -> RattleType(RattleType.SLICE, null)
                    // `a[1..]` is of the same type as `a`
                    generateSequence(last.firstChild) { it.nextSibling }.any { it.elementType === RattleTokens.OPERATOR && it.text.startsWith("..") } -> of(before, depth + 1)
                    else -> of(before, depth + 1)?.let(::item)
                }
                "{" -> (before as? ReferenceElement)?.let(::targets)?.singleOrNull()?.takeIf { it.elementType === RattleElements.STRUCT }?.let(::named)
                    ?: before?.takeIf { it.text == "Self" }?.let(::own)
                else -> ofCall(last, before, depth)
            }
            else -> null
        }
    }

    private fun ofCall(arguments: PsiElement, before: PsiElement?, depth: Int): RattleType? {
        if (before?.text == "!") return if (back(before)?.text == "format") RattleType("String", null) else null
        if (before?.text == "Self") return own(before)
        val callee = if (before?.text == ">" || before?.text == ">>") Modules.behindArguments(before) else before
        if (callee !is ReferenceElement) {
            if (generateSequence(arguments.firstChild) { it.nextSibling }.any { it.elementType === RattleTokens.OPERATOR && it.text in RANGES }) return RattleType(RattleType.RANGE, null)
            // `(a)`, `(&a)` or `(*a)`
            val inner = arguments.children.singleOrNull { it is ReferenceElement || it is NamedElement } ?: return null
            return if (back(inner)?.text in setOf("(", "&", "*", "mut") && next(inner)?.text == ")") of(inner, depth + 1) else null
        }
        val receiver = back(callee)?.takeIf { it.elementType === RattleTokens.DOT }?.let(::back)
        if (receiver != null) {
            if (callee.text in SAME) return of(receiver, depth + 1)
            if (callee.text in UNWRAPPING) of(receiver, depth + 1)?.takeIf { it.name in WRAPPERS }?.argument()?.let { return it }
        }
        val target = targets(callee).singleOrNull() ?: return null
        return when (target.elementType) {
            RattleElements.FUNCTION -> {
                val result = next(generateSequence(target.firstChild) { it.nextSibling }.firstOrNull { it.text == "->" } ?: return null)
                // What a trait's method gives as `Self` is the type that it was called on
                if (result?.text == "Self" && target.parent?.parent.elementType === RattleElements.TRAIT) {
                    if (receiver != null) of(receiver, depth + 1) else (Modules.qualifier(callee) as? ReferenceElement)?.let { RattleType(it.text, it) }
                } else {
                    at(result)
                }
            }
            RattleElements.STRUCT, RattleElements.VARIANT -> named(target)
            else -> null
        }
    }

    private fun ofDeclaration(target: PsiElement, depth: Int): RattleType? = when (target.elementType) {
        RattleElements.BINDING -> ofVariable(target, depth)
        RattleElements.FIELD, RattleElements.CONSTANT -> at(next(generateSequence(target.firstChild) { it.nextSibling }.firstOrNull { it.text == ":" }))
        RattleElements.STRUCT, RattleElements.VARIANT -> named(target)
        else -> null
    }

    private fun named(target: PsiElement): RattleType? {
        val type = if (target.elementType === RattleElements.VARIANT) target.parent?.parent else target
        return (type as? NamedElement)?.let { RattleType(it.name ?: return null, it) }
    }

    /** What a list or a slice holds. */
    private fun item(type: RattleType): RattleType? = inside(type).firstOrNull { it.name in LISTS }?.argument()

    /** The type of `a.0` where `a` has this [type]. */
    private fun part(type: RattleType, index: Int): RattleType? {
        if (type.name == RattleType.TUPLE) return type.argument(index)
        val target = type.mention.let { if (it is NamedElement) it else targets(it).singleOrNull() } ?: return null
        return partOf(target, index)
    }

    private fun partOf(target: PsiElement, index: Int): RattleType? = at(partsOf(target).getOrNull(index))

    /** Where the type of each part of a `struct A(pub u8, B)` starts. */
    private fun partsOf(target: PsiElement): List<PsiElement> {
        val fields = target.children.firstOrNull { it.elementType === RattleElements.BLOCK && it.firstChild.text == "(" && back(it)?.text != "pub" } ?: return emptyList()
        return parts(next(fields.firstChild)).mapNotNull { first ->
            var part: PsiElement? = first
            while (part != null && (part.text == "pub" || part.elementType === RattleElements.BLOCK && back(part)?.text == "pub")) part = next(part)
            part
        }
    }

    /** Where the types of `a.0`, `a.1` and so on start, where `a` has this [type]. */
    fun numbered(type: RattleType): List<PsiElement> =
        if (type.name == RattleType.TUPLE) parts(type.arguments) else declarations(type).singleOrNull()?.takeIf { it.elementType === RattleElements.STRUCT }?.let(::partsOf).orEmpty()

    fun declarations(type: RattleType): List<PsiElement> = type.mention.let { if (it is NamedElement) listOf(it) else targets(it) }

    private fun ofVariable(variable: PsiElement, depth: Int): RattleType? {
        val pattern = generateSequence(variable.parent) { it.parent }.takeWhile { it !is SourceFile }.firstOrNull { it.elementType === RattleElements.PATTERN } ?: return null
        return inPattern(generateSequence(pattern.firstChild) { it.nextSibling }.filter { it.textLength > 0 && it.text.isNotBlank() }.toList(), variable, matched(pattern, depth) ?: return null)
    }

    /** The type of what is matched with [pattern]. */
    private fun matched(pattern: PsiElement, depth: Int): RattleType? {
        val sign = next(pattern)
        val owner = pattern.parent
        return when {
            sign?.text == ":" -> at(next(sign))
            owner.elementType === RattleElements.LET && sign?.text == "=" -> ofInitializer(next(sign), depth)
            // `for a in all`
            owner.elementType === RattleElements.LET && sign?.text == "in" -> {
                val end = generateSequence(next(sign)) { next(it) }.lastOrNull() ?: return null
                val call = back(end) as? ReferenceElement
                val list = if (call?.text in ITERATING && back(call).elementType === RattleTokens.DOT) of(back(back(call)), depth + 1) else ofInitializer(next(sign), depth)
                list?.let(::item)
            }
            owner.elementType === RattleElements.ARM -> of(back(owner.parent), depth + 1)
            else -> null
        }
    }

    private fun ofInitializer(first: PsiElement?, depth: Int): RattleType? {
        var last: PsiElement? = null
        for (part in generateSequence(first) { next(it) }) {
            if (part.elementType === RattleTokens.SEMICOLON) break
            // An operator between two values gives one of a type that isn't known here
            if (part.elementType === RattleTokens.OPERATOR && part.text !in CHAIN || part.elementType === RattleTokens.KEYWORD && part.text !in setOf("mut", "self", "Self", "crate", "super")
                || part.elementType === RattleElements.CONTROL) return null
            last = part
        }
        return of(last, depth + 1)
    }

    /** The type of [variable] in a pattern of these [parts], such as `Some((a, _))`, that is matched with a [type]. */
    private fun inPattern(parts: List<PsiElement>, variable: PsiElement, type: RattleType): RattleType? {
        val pattern = parts.dropWhile { it.text in setOf("&", "&&", "mut", "ref", "box") }
        val first = pattern.firstOrNull() ?: return null
        if (first === variable) return type.takeIf { pattern.size == 1 }
        val open = pattern.indexOfFirst { it.text == "(" || it.text == "[" || it.text == "{" }
        if (open < 0) return null
        var index = 0
        var start = open + 1
        var level = 0
        for (i in open + 1 until pattern.size) {
            val text = pattern[i].text
            val isEnd = level == 0 && (text == "," || text == ")" || text == "]" || text == "}")
            if (isEnd) {
                val inner = pattern.subList(start, i)
                if (inner.any { it === variable }) {
                    val kind = pattern[open].text
                    val inside = when {
                        kind == "[" -> item(type)
                        kind == "{" -> return null
                        open == 0 -> inside(type).firstOrNull { it.name == RattleType.TUPLE }?.argument(index)
                        else -> {
                            val constructor = pattern[open - 1]
                            when (constructor.text) {
                                "Some", "Ok" -> type.takeIf { it.name in WRAPPERS }?.argument()
                                "Err" -> type.takeIf { it.name in WRAPPERS }?.argument(1)
                                else -> targets(constructor).singleOrNull()?.let { partOf(it, index) }
                            }
                        }
                    }
                    return inside?.let { inPattern(inner, variable, it) }
                }
                index++
                start = i + 1
            }
            if (text == "(" || text == "[" || text == "{") level++
            if (text == ")" || text == "]" || text == "}") level--
        }
        return null
    }

    /** What code that has a value of this type can use too, the nearest first. */
    fun inside(type: RattleType): Sequence<RattleType> = sequence {
        var current: RattleType? = type
        var steps = 0
        while (current != null && steps++ < MAX_DEPTH) {
            yield(current)
            current = when (current.name) {
                "String" -> RattleType(RattleType.TEXT, null)
                "Vec" -> RattleType(RattleType.SLICE, null)
                // The library has their methods in types of its own
                RattleType.TEXT -> RattleType("RefStr", null)
                RattleType.SLICE -> RattleType("RefSlice", null)
                "RefStr" -> RattleType("MutStr", null)
                "RefSlice" -> RattleType("MutSlice", null)
                in POINTERS -> current.argument()
                else -> null
            }
        }
    }

    private val TYPES = setOf(Kind.STRUCT, Kind.ENUM, Kind.TRAIT)
    private val CHAIN = setOf("&", "*", "?", "::", "<", ">", ">>")
    private val WRAPPERS = setOf("Option", "Result")
    private val UNWRAPPING = setOf("unwrap", "expect", "unwrap_or", "unwrap_or_default", "unwrap_or_else")
    private val SAME = setOf("clone", "as_ref", "as_mut", "by_ref", "to_owned")
    private val POINTERS = setOf("Box", "Rc", "Arc", "Ref", "RefMut", "MutexGuard", "RwLockReadGuard", "RwLockWriteGuard", "Pin", "ManuallyDrop", "Cow")
    private val LISTS = setOf("Vec", RattleType.SLICE, "VecDeque", "Option")
    private val ITERATING = setOf("iter", "iter_mut", "into_iter", "drain")
    private val RANGES = setOf("..", "..=")
    private const val MAX_DEPTH = 12
}
