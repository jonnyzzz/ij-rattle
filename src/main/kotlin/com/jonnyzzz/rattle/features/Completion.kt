package com.jonnyzzz.rattle.features

import com.intellij.codeInsight.AutoPopupController
import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.PlainPrefixMatcher
import com.intellij.codeInsight.completion.PrioritizedLookupElement
import com.intellij.codeInsight.editorActions.TypedHandlerDelegate
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleElements
import com.jonnyzzz.rattle.RattleFile
import com.jonnyzzz.rattle.RattleTokens
import com.jonnyzzz.rattle.antt.AnttElements
import com.jonnyzzz.rattle.antt.AnttLanguage
import com.jonnyzzz.rattle.antt.AnttTokens
import com.jonnyzzz.rattle.psi.AnttScope
import com.jonnyzzz.rattle.psi.Crate
import com.jonnyzzz.rattle.psi.DeclarationIndex
import com.jonnyzzz.rattle.psi.Kind
import com.jonnyzzz.rattle.psi.Members
import com.jonnyzzz.rattle.psi.Modules
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.RattleScope
import com.jonnyzzz.rattle.psi.SourceFile
import com.jonnyzzz.rattle.psi.Types
import com.jonnyzzz.rattle.psi.back

/** Completes names, keywords and attributes, and AnTT's symbols from names such as `\to`. */
class SourceCompletion : CompletionContributor() {
    override fun fillCompletionVariants(parameters: CompletionParameters, result: CompletionResultSet) {
        val position = parameters.position
        val text = parameters.editor.document.charsSequence
        if (symbols(text, parameters.offset, result)) return
        if (position.elementType in COMMENTS_AND_TEXTS) return

        if (position.elementType?.language === AnttLanguage) antt(position, prefixed(text, parameters.offset, result))
        else rattle(position, result)
    }

    /** What follows a `\`. */
    private fun symbols(text: CharSequence, offset: Int, result: CompletionResultSet): Boolean {
        var start = offset
        while (start > 0 && !text[start - 1].isWhitespace() && text[start - 1] != '\\' && offset - start < MAX_SYMBOL) start--
        if (start == 0 || text[start - 1] != '\\') return false
        val matching = result.withPrefixMatcher(PlainPrefixMatcher(text.subSequence(start - 1, offset).toString(), true))
        for ((symbol, names) in SYMBOLS) for (name in names.split(' ')) {
            matching.addElement(LookupElementBuilder.create("$symbol$name", "\\$name").withPresentableText(symbol).withTailText("  \\$name", true)
                .withInsertHandler { context, _ -> context.document.replaceString(context.startOffset, context.tailOffset, symbol) })
        }
        result.stopHere()
        return true
    }

    /** With all of AnTT's name in front of the caret as the prefix, such as `map-`. */
    private fun prefixed(text: CharSequence, offset: Int, result: CompletionResultSet): CompletionResultSet {
        var start = offset
        while (start > 0 && com.jonnyzzz.rattle.antt.AnttScanner.isNameChar(text[start - 1])) start--
        return result.withPrefixMatcher(text.subSequence(start, offset).toString())
    }

    private fun antt(position: PsiElement, result: CompletionResultSet) {
        val element = position.parent
        val file = position.containingFile
        val dot = element.prevSibling.elementType === AnttTokens.DOT
        val import = PsiTreeUtil.findFirstParent(element) { it.elementType === AnttElements.IMPORT }
        if (import != null) {
            val isItem = import.node.firstChildNode.let { first -> generateSequence(first) { it.treeNext } }
                .takeWhile { it.startOffset < element.textRange.startOffset }.any { it.elementType === AnttTokens.KEYWORD && it.text == "use" && it !== import.node.firstChildNode }
            if (isItem) {
                val path = import.children.takeWhile { PsiTreeUtil.skipWhitespacesAndCommentsBackward(it)?.text != "use" }.map { it.text }
                for (module in AnttScope.moduleFiles(path, element)) AnttScope.exportedNames(module).forEach { result.addElement(lookup(it)) }
            }
            return
        }
        if (dot) {
            // What the name in front of the dot leads to, if it is a module
            val owner = element.prevSibling.prevSibling?.reference?.resolve() as? SourceFile ?: return
            AnttScope.exportedNames(owner).forEach { result.addElement(lookup(it)) }
            return
        }

        val seen = mutableSetOf<String>()
        fun add(name: String, element: PsiElement?) {
            // An operator is offered as code has it
            for (part in name.split('◌')) if (part.isNotEmpty() && seen.add(part)) {
                result.addElement(PrioritizedLookupElement.withPriority((element as? NamedElement)?.let { lookup(it, part) } ?: LookupElementBuilder.create(part), 10.0))
            }
        }
        AnttScope.binder(element) { add(it.name!!, it); false }
        AnttScope.visible(element).forEach { add(it.name ?: return@forEach, it) }
        AnttScope.importedNames(file).forEach { (name, item) -> add(name, item.reference?.resolve()) }
        if (file is RattleFile) {
            var parent: PsiElement? = element
            while (parent != null && parent !is SourceFile) {
                AnttScope.clauseNames(parent).forEach { add(it.name ?: return@forEach, it) }
                parent = parent.parent
            }
            listOf("result", "self", "specs").forEach { add(it, null) }
        }
        ANTT_KEYWORDS.filter(seen::add).forEach { result.addElement(LookupElementBuilder.create(it).bold()) }
    }

    private fun rattle(position: PsiElement, result: CompletionResultSet) {
        val element = position.parent
        val before = PsiTreeUtil.prevVisibleLeaf(position)
        if (PsiTreeUtil.findFirstParent(position) { it.elementType === RattleElements.ATTRIBUTE } != null) {
            ATTRIBUTES.forEach { result.addElement(LookupElementBuilder.create(it)) }
            return
        }
        val seen = mutableSetOf<NamedElement>()
        fun add(named: NamedElement, priority: Double) {
            if (named.name != null && seen.add(named)) result.addElement(PrioritizedLookupElement.withPriority(lookup(named), priority))
        }
        val crate = Crate.of(element)
        fun crateNames(accepts: (NamedElement) -> Boolean) {
            if (crate == null) return
            for (name in DeclarationIndex.names(element.project)) if (result.prefixMatcher.prefixMatches(name)) {
                DeclarationIndex.find(name, element.project, crate.scope).filter { it.containingFile is RattleFile && accepts(it) }.forEach { add(it, 1.0) }
            }
        }
        // `use a::{b, c}`
        if (before?.text != "::" && Modules.qualifier(element) != null) return Members.behind(element).forEach { add(it, 20.0) }
        when {
            before.elementType === RattleTokens.DOT -> {
                val type = Types.of(back(before))
                val members = type?.let { Members.ofValue(it, element) }.orEmpty()
                val numbered = type?.let { Types.inside(it).map(Types::numbered).firstOrNull { parts -> parts.isNotEmpty() } }.orEmpty()
                numbered.forEachIndexed { index, part -> result.addElement(LookupElementBuilder.create(index.toString()).withTypeText(Members.typeText(part), true)) }
                members.forEach { add(it, 20.0) }
                if (members.isNotEmpty() || numbered.isNotEmpty()) {
                    val names = members.mapTo(mutableSetOf()) { it.name }
                    crate?.let(Members::ofTraits).orEmpty().filter { it.name !in names }.forEach { add(it, 1.0) }
                    return
                }
                return crateNames { it.kind == Kind.FIELD || it.kind == Kind.FUNCTION && it.container != null }
            }
            before?.text == "::" -> {
                val members = Members.behind(element)
                members.forEach { add(it, 20.0) }
                val owner = PsiTreeUtil.prevVisibleLeaf(before)?.text
                // Those with `#[macro_export]` are in the root, wherever they are written
                if (members.isNotEmpty()) return if (owner == "crate") crateNames { it.kind == Kind.MACRO } else Unit
                return crateNames { it.container == owner || it.container == null && (owner == "crate" || it.containingFile.name == "$owner.rt") }
            }
        }
        RattleScope.variables(element).forEach { add(it, 20.0) }
        RattleScope.topLevel(position.containingFile.originalFile).forEach { add(it, 10.0) }
        crateNames { !it.kind.isMember && it.container == null }
        KEYWORDS.forEach { result.addElement(LookupElementBuilder.create(it).bold()) }
        for (clause in CLAUSES) {
            result.addElement(LookupElementBuilder.create(clause).bold().withTailText(" { .. }", true).withInsertHandler { context, _ ->
                val end = context.tailOffset
                if (!context.document.charsSequence.startsWith(" {", end)) {
                    context.document.insertString(end, " {  }")
                    context.editor.caretModel.moveToOffset(end + 3)
                }
            })
        }
    }

    private fun lookup(element: NamedElement, name: String = element.name!!): LookupElement =
        LookupElementBuilder.create(element, name).withIcon(element.kind.icon).withTailText(Members.parameters(element))
            .withTypeText(Members.typeOf(element) ?: element.container ?: element.containingFile.name, true)

    companion object {
        private const val MAX_SYMBOL = 12
        private val COMMENTS_AND_TEXTS = setOf(
            RattleTokens.LINE_COMMENT, RattleTokens.BLOCK_COMMENT, RattleTokens.DOC_COMMENT, RattleTokens.STRING, RattleTokens.CHAR,
            AnttTokens.LINE_COMMENT, AnttTokens.BLOCK_COMMENT, AnttTokens.STRING,
        )
        private val KEYWORDS = listOf(
            "as", "async", "await", "break", "const", "continue", "crate", "dyn", "else", "enum", "extern", "false", "fn", "for", "if",
            "impl", "in", "let", "loop", "match", "mod", "move", "mut", "pub", "ref", "return", "self", "Self", "static", "struct", "super",
            "trait", "true", "type", "unsafe", "use", "where", "while",
        )
        private val CLAUSES = listOf("requires", "ensures", "ghost", "total_if", "panics_only_if", "always", "canceled", "spec")
        private val ANTT_KEYWORDS = listOf(
            "abbrev", "as", "axiom", "data", "deriving", "do", "elim", "from", "in", "infix", "infixl", "infixr", "instance", "let", "mod",
            "mutual", "open", "pattern", "pub", "record", "ruleset", "Type", "unfold", "unfoldable", "unfolding", "use", "where",
        )
        private val ATTRIBUTES = listOf(
            "total", "partial", "never_panics", "unconfined", "derive", "inline", "test", "cfg", "repr", "cold", "allow", "dialect",
            "targets", "keyed_by", "macro_export", "track_caller", "default",
        )

        /** AnTT has no other spelling for its symbols, so these are names to type them by. */
        val SYMBOLS = mapOf(
            "→" to "to r", "λ" to "lambda l", "×" to "times x", "↦" to "mapsto", "≡" to "== equiv", "≢" to "ne", "◌" to "o place",
            "⊎" to "uplus u+", "∷" to "::", "∙" to ". cdot", "≤" to "le <=", "≥" to "ge >=", "ℕ" to "bN nat", "ℤ" to "bZ int", "ℚ" to "bQ",
            "ℝ" to "bR real", "⊤" to "top", "⊥" to "bot", "⦃" to "{{", "⦄" to "}}", "«" to "<<", "»" to ">>", "ℓ" to "ell", "𝓁" to "level",
            "⊔" to "sqcup join", "𝕀" to "bI", "𝔽" to "bF", "←" to "gets leftarrow", "∧" to "and", "∨" to "or", "¬" to "not", "∈" to "in",
            "∘" to "comp circ", "⟨" to "<", "⟩" to ">", "¹" to "^1", "⁻¹" to "^-1 inv", "₀" to "_0", "₁" to "_1", "₂" to "_2",
            "α" to "alpha", "β" to "beta", "γ" to "gamma", "Γ" to "Gamma", "Δ" to "Delta", "ε" to "epsilon", "φ" to "phi", "ψ" to "psi",
            "Σ" to "Sigma", "Π" to "Pi", "ω" to "omega",
        )
    }
}

/** Offers symbols as soon as a `\` is typed in AnTT. */
class SymbolTyping : TypedHandlerDelegate() {
    override fun checkAutoPopup(char: Char, project: Project, editor: Editor, file: PsiFile): Result {
        if (char != '\\' || file !is SourceFile) return Result.CONTINUE
        val element = file.findElementAt((editor.caretModel.offset - 1).coerceAtLeast(0))
        if (file is RattleFile && element.elementType?.language !== AnttLanguage && element?.parent.elementType !== RattleElements.BLOCK) return Result.CONTINUE
        AutoPopupController.getInstance(project).scheduleAutoPopup(editor)
        return Result.STOP
    }
}
