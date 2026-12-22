package com.jonnyzzz.rattle.psi

import com.intellij.extapi.psi.ASTWrapperPsiElement
import com.intellij.extapi.psi.PsiFileBase
import com.intellij.icons.AllIcons
import com.intellij.lang.ASTNode
import com.intellij.lang.Language
import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.util.TextRange
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.PsiReference
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.impl.source.tree.LeafElement
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.LocalSearchScope
import com.intellij.psi.search.SearchScope
import com.intellij.psi.tree.IElementType
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleFileType
import com.jonnyzzz.rattle.RattleTokens
import com.jonnyzzz.rattle.antt.AnttElements
import com.jonnyzzz.rattle.antt.AnttFileType
import com.jonnyzzz.rattle.antt.AnttLanguage
import javax.swing.Icon

abstract class SourceFile(viewProvider: FileViewProvider, language: Language) : PsiFileBase(viewProvider, language)

open class SourceElement(node: ASTNode) : ASTWrapperPsiElement(node)

/** Something with a name that other code can mention. */
class NamedElement(node: ASTNode) : SourceElement(node), PsiNameIdentifierOwner {
    val kind: Kind = Kind.of(node.elementType)!!

    override fun getNameIdentifier(): PsiElement? =
        if (kind.isWholeName) firstChild else node.findChildByType(RattleTokens.IDENTIFIER)?.psi

    override fun getName(): String? = nameIdentifier?.text?.removePrefix("r#")?.removeSurrounding("«", "»")

    override fun getTextOffset(): Int = nameIdentifier?.textRange?.startOffset ?: super.getTextOffset()

    override fun setName(name: String): PsiElement {
        nameIdentifier?.let { replaceName(it, name) }
        return this
    }

    /** Removes the whole declaration, or one name of several, with its comments and without a gap. */
    override fun delete() {
        val whole = if (elementType === AnttElements.DECLARED_NAME && declaredNames(declaration).size > 1) this else declaration
        var first = whole
        // Comments right above it are about it, and those behind an empty line aren't
        if (whole !== this || elementType !== AnttElements.DECLARED_NAME) while (true) {
            val gap = first.prevSibling as? PsiWhiteSpace ?: break
            val comment = gap.prevSibling as? PsiComment ?: break
            val before = comment.prevSibling
            if (gap.text.count { it == '\n' } != 1 || before != null && !(before is PsiWhiteSpace && '\n' in before.text)) break
            first = comment
        }
        var last = whole
        generateSequence(whole.nextSibling) { it.nextSibling }.firstOrNull { it !is PsiWhiteSpace }?.let { if (it.text == ",") last = it }

        val after = last.nextSibling as? PsiWhiteSpace
        val following = if (after != null) after.nextSibling else last.nextSibling
        val isLast = following == null || following.text == "}" || following.text == ")"
        if (after != null && !isLast) last = after
        else (first.prevSibling as? PsiWhiteSpace)?.let { first = it }
        whole.parent.node.removeRange(first.node, last.node.treeNext)
    }

    /** What declares it, which for a name in AnTT is the signature that it stands in. */
    val declaration: PsiElement
        get() = if (elementType === AnttElements.DECLARED_NAME) parent else this

    /** The name of the type or the module that it is a member of. */
    val container: String?
        get() {
            var parent = declaration.parent
            while (parent != null && parent !is SourceFile) {
                when (parent.elementType) {
                    RattleElements.IMPL -> return implementedType(parent)
                    AnttElements.DATA, AnttElements.RECORD, AnttElements.MODULE ->
                        declaredNames(parent).firstOrNull()?.let { return it.name }
                    AnttElements.SIGNATURE -> return declaredNames(parent).firstOrNull()?.name
                }
                if (parent is NamedElement) return parent.name
                parent = parent.parent
            }
            return null
        }

    override fun getUseScope(): SearchScope =
        if (kind.isLocal) LocalSearchScope(containingFile) else GlobalSearchScope.projectScope(project)

    override fun getPresentation(): ItemPresentation = object : ItemPresentation {
        override fun getPresentableText(): String? = name
        override fun getLocationString(): String = listOfNotNull(container, containingFile.name).joinToString(" in ")
        override fun getIcon(unused: Boolean): Icon = kind.icon
    }

    override fun getIcon(flags: Int): Icon = kind.icon

    /** A constructor in a pattern looks like a variable until imports are known. */
    override fun getReference(): PsiReference? = if (elementType === AnttElements.BINDER && isInPattern) AnttReference(this) else null

    private val isInPattern: Boolean get() = PsiTreeUtil.findFirstParent(this) { it.elementType === AnttElements.PATTERN } != null
}

/** A mention of a name. */
class ReferenceElement(node: ASTNode) : SourceElement(node) {
    override fun getReference(): PsiReference =
        if (elementType === AnttElements.REFERENCE) AnttReference(this) else RattleReference(this)
}

fun createPsi(node: ASTNode): PsiElement = when {
    Kind.of(node.elementType) != null -> NamedElement(node)
    node.elementType === RattleElements.REFERENCE || node.elementType === AnttElements.REFERENCE -> ReferenceElement(node)
    else -> SourceElement(node)
}

enum class Kind(
    val type: IElementType, val title: String, val icon: Icon,
    val isLocal: Boolean = false, val isMember: Boolean = false, val isWholeName: Boolean = false,
) {
    FUNCTION(RattleElements.FUNCTION, "function", AllIcons.Nodes.Function),
    STRUCT(RattleElements.STRUCT, "struct", AllIcons.Nodes.Class),
    ENUM(RattleElements.ENUM, "enum", AllIcons.Nodes.Enum),
    TRAIT(RattleElements.TRAIT, "trait", AllIcons.Nodes.Interface),
    MODULE(RattleElements.MODULE, "module", AllIcons.Nodes.Module),
    TYPE_ALIAS(RattleElements.TYPE_ALIAS, "type", AllIcons.Nodes.Type),
    CONSTANT(RattleElements.CONSTANT, "constant", AllIcons.Nodes.Constant),
    MACRO(RattleElements.MACRO, "macro", AllIcons.Nodes.Template),
    FIELD(RattleElements.FIELD, "field", AllIcons.Nodes.Field, isMember = true),
    VARIANT(RattleElements.VARIANT, "variant", AllIcons.Nodes.Constant, isMember = true),
    GHOST(RattleElements.GHOST, "ghost member", AllIcons.Nodes.Property, isMember = true),
    TYPE_PARAMETER(RattleElements.TYPE_PARAMETER, "type parameter", AllIcons.Nodes.Type, isLocal = true, isWholeName = true),
    BINDING(RattleElements.BINDING, "variable", AllIcons.Nodes.Variable, isLocal = true, isWholeName = true),
    ANTT_NAME(AnttElements.DECLARED_NAME, "definition", AllIcons.Nodes.Function, isWholeName = true),
    ANTT_BINDER(AnttElements.BINDER, "variable", AllIcons.Nodes.Variable, isLocal = true, isWholeName = true),
    ANTT_ALIAS(AnttElements.ALIAS, "import", AllIcons.Nodes.Alias, isLocal = true, isWholeName = true);

    companion object {
        private val byType = entries.associateBy { it.type }
        fun of(type: IElementType): Kind? = byType[type]
    }
}

fun declaredNames(declaration: PsiElement): List<NamedElement> =
    PsiTreeUtil.getChildrenOfTypeAsList(declaration, NamedElement::class.java).filter { it.elementType === AnttElements.DECLARED_NAME }

/** The `Vec` of `impl<T> Clone for Vec<T>`, or `[]` for a slice. */
fun implementedType(impl: PsiElement): String? = implemented(impl).let { if (it.elementType === RattleElements.BLOCK) RattleType.SLICE else it?.text }

fun implementedMention(impl: PsiElement): ReferenceElement? = implemented(impl) as? ReferenceElement

private fun implemented(impl: PsiElement): PsiElement? {
    var found: PsiElement? = null
    var angles = 0
    var child = impl.firstChild
    while (child != null && (child.elementType !== RattleElements.BLOCK || child.firstChild.text != "{")) {
        val text = if (child.firstChild == null) child.text else ""
        when {
            child.elementType === RattleTokens.OPERATOR && text == "<" -> angles++
            child.elementType === RattleTokens.OPERATOR && (text == ">" || text == ">>") -> angles -= text.length
            child.elementType === RattleTokens.KEYWORD && text == "for" -> found = null
            child.elementType === RattleTokens.KEYWORD && text == "where" -> return found
            // The last name of a path is the type's
            angles == 0 && (child.elementType === RattleElements.REFERENCE || child.elementType === RattleElements.BLOCK && child.firstChild.text == "[") -> found = child
        }
        child = child.nextSibling
    }
    return found
}

fun implementedTrait(impl: PsiElement): String? {
    var found: String? = null
    var angles = 0
    var child = impl.firstChild
    while (child != null && child.elementType !== RattleElements.BLOCK) {
        val text = child.text
        when {
            child.elementType === RattleTokens.OPERATOR && text == "<" -> angles++
            child.elementType === RattleTokens.OPERATOR && (text == ">" || text == ">>") -> angles -= text.length
            child.elementType === RattleTokens.KEYWORD && text == "for" -> return found
            child.elementType === RattleElements.REFERENCE && angles == 0 -> found = text
        }
        child = child.nextSibling
    }
    return null
}

internal fun replaceName(leaf: PsiElement, name: String) {
    val isAntt = leaf.elementType?.language === AnttLanguage
    val factory = PsiFileFactory.getInstance(leaf.project)
    val file = if (isAntt) factory.createFileFromText("a.antt", AnttFileType, name) else factory.createFileFromText("a.rt", RattleFileType, name)
    val new = PsiTreeUtil.getDeepestFirst(file)
    leaf.node.treeParent.replaceChild(leaf.node, (new.node as LeafElement).copyElement())
}

internal fun wholeRange(element: PsiElement) = TextRange(0, element.textLength)

private val SCOPES = setOf(
    RattleElements.PATTERN, RattleElements.LET, RattleElements.BLOCK,
    AnttElements.PATTERN, AnttElements.LET, AnttElements.BLOCK, AnttElements.MODULE,
)

/** The children of [parent] that declare or bind something. A long run of names and signs may have few of them. */
internal fun scopesIn(parent: PsiElement): List<PsiElement> = CachedValuesManager.getCachedValue(parent) {
    CachedValueProvider.Result.create(parent.children.filter { it.elementType in SCOPES || it is NamedElement }, parent.containingFile)
}

/** Those in front of [element] among its siblings, the nearest first. */
internal fun scopesBefore(element: PsiElement): List<PsiElement> {
    val scopes = scopesIn(element.parent)
    val offset = element.textRange.startOffset
    val end = scopes.binarySearch { it.textRange.startOffset.compareTo(offset) }.let { if (it < 0) -it - 1 else it }
    return scopes.subList(0, end).asReversed()
}
