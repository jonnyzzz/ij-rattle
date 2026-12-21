package com.jonnyzzz.rattle.antt

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.lexer.Lexer
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors as Defaults
import com.intellij.openapi.editor.HighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.colors.TextAttributesKey.createTextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.openapi.options.colors.AttributesDescriptor
import com.intellij.openapi.options.colors.ColorDescriptor
import com.intellij.openapi.options.colors.ColorSettingsPage
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.RattleAnnotator
import com.jonnyzzz.rattle.RattleIcons
import com.jonnyzzz.rattle.psi.AnttScope
import com.jonnyzzz.rattle.psi.Kind
import com.jonnyzzz.rattle.psi.NamedElement
import javax.swing.Icon

object AnttColors {
    @JvmField val LINE_COMMENT = createTextAttributesKey("ANTT_LINE_COMMENT", Defaults.LINE_COMMENT)
    @JvmField val BLOCK_COMMENT = createTextAttributesKey("ANTT_BLOCK_COMMENT", Defaults.BLOCK_COMMENT)
    @JvmField val KEYWORD = createTextAttributesKey("ANTT_KEYWORD", Defaults.KEYWORD)
    @JvmField val STRING = createTextAttributesKey("ANTT_STRING", Defaults.STRING)
    @JvmField val NUMBER = createTextAttributesKey("ANTT_NUMBER", Defaults.NUMBER)
    @JvmField val OPERATOR = createTextAttributesKey("ANTT_OPERATOR", Defaults.OPERATION_SIGN)
    @JvmField val TYPE = createTextAttributesKey("ANTT_TYPE", Defaults.CLASS_NAME)
    @JvmField val NAME = createTextAttributesKey("ANTT_NAME", Defaults.IDENTIFIER)
    @JvmField val DECLARATION = createTextAttributesKey("ANTT_DECLARATION", Defaults.FUNCTION_DECLARATION)
    @JvmField val VARIABLE = createTextAttributesKey("ANTT_VARIABLE", Defaults.PARAMETER)
    @JvmField val FIELD = createTextAttributesKey("ANTT_FIELD", Defaults.INSTANCE_FIELD)
    @JvmField val TACTIC = createTextAttributesKey("ANTT_TACTIC", Defaults.KEYWORD)
    @JvmField val HOLE = createTextAttributesKey("ANTT_HOLE", Defaults.METADATA)
    @JvmField val BRACKETS = createTextAttributesKey("ANTT_BRACKETS", Defaults.BRACKETS)
    @JvmField val PUNCTUATION = createTextAttributesKey("ANTT_PUNCTUATION", Defaults.DOT)
}

class AnttSyntaxHighlighter : SyntaxHighlighterBase() {
    override fun getHighlightingLexer(): Lexer = AnttLexer()

    override fun getTokenHighlights(type: IElementType): Array<TextAttributesKey> = pack(
        when (type) {
            AnttTokens.LINE_COMMENT -> AnttColors.LINE_COMMENT
            AnttTokens.BLOCK_COMMENT -> AnttColors.BLOCK_COMMENT
            AnttTokens.KEYWORD -> AnttColors.KEYWORD
            AnttTokens.STRING -> AnttColors.STRING
            AnttTokens.NUMBER -> AnttColors.NUMBER
            AnttTokens.SIGN, AnttTokens.OPERATOR -> AnttColors.OPERATOR
            AnttTokens.TYPE_NAME -> AnttColors.TYPE
            AnttTokens.NAME -> AnttColors.NAME
            AnttTokens.HOLE, AnttTokens.HOLE_OPEN, AnttTokens.HOLE_CLOSE -> AnttColors.HOLE
            AnttTokens.LBRACE, AnttTokens.RBRACE, AnttTokens.LPAREN, AnttTokens.RPAREN, AnttTokens.LBRACKET,
            AnttTokens.RBRACKET, AnttTokens.LINSTANCE, AnttTokens.RINSTANCE -> AnttColors.BRACKETS
            AnttTokens.DOT, AnttTokens.COMMA, AnttTokens.SEMICOLON, AnttTokens.AT -> AnttColors.PUNCTUATION
            TokenType.BAD_CHARACTER -> HighlighterColors.BAD_CHARACTER
            else -> null
        }
    )
}

class AnttSyntaxHighlighterFactory : SyntaxHighlighterFactory() {
    override fun getSyntaxHighlighter(project: Project?, file: VirtualFile?): SyntaxHighlighter = AnttSyntaxHighlighter()
}

class AnttColorSettingsPage : ColorSettingsPage {
    override fun getDisplayName(): String = "AnTT"
    override fun getIcon(): Icon = RattleIcons.ANTT
    override fun getHighlighter(): SyntaxHighlighter = AnttSyntaxHighlighter()
    override fun getAttributeDescriptors(): Array<AttributesDescriptor> = DESCRIPTORS
    override fun getColorDescriptors(): Array<ColorDescriptor> = ColorDescriptor.EMPTY_ARRAY
    override fun getAdditionalHighlightingTagToDescriptorMap(): Map<String, TextAttributesKey> = TAGS

    override fun getDemoText(): String = """
        {- Lists, and
           their length -}
        from Prim.Native.Nat use ℕ, ◌+◌
        from std.Logic use ◌≡◌, refl

        infixr 5 ◌∷◌
        data List {ℓ} (A : Type ℓ) : Type ℓ where
          []  : List A
          ◌∷◌ : A → List A → List A

        abbrev pub <def>length</def> {<var>ℓ</var>} : {<var>A</var> : Type <var>ℓ</var>} → List <var>A</var> → ℕ
        <def>length</def> = elim [ [] ↦ 0 | _ ∷ (_ → <var>n</var>) ↦ <var>n</var> + 1 ]

        <def>shorter</def> : (<var>p</var> : Pair) → <var>p</var>.<field>first</field> < <var>p</var>.<field>second</field> + 1
        <def>shorter</def> <var>p</var> = <tactic>omega</tactic>

        -- Still to be proved
        <def>example</def> : length [ b'a', 0x1f ] ≡ 2
        <def>example</def> = ?
    """.trimIndent()

    private companion object {
        val TAGS = mapOf(
            "def" to AnttColors.DECLARATION, "var" to AnttColors.VARIABLE, "field" to AnttColors.FIELD, "tactic" to AnttColors.TACTIC,
        )
        val DESCRIPTORS = arrayOf(
            AttributesDescriptor("Comments//Line comment", AnttColors.LINE_COMMENT),
            AttributesDescriptor("Comments//Block comment", AnttColors.BLOCK_COMMENT),
            AttributesDescriptor("Keyword", AnttColors.KEYWORD),
            AttributesDescriptor("Text", AnttColors.STRING),
            AttributesDescriptor("Number", AnttColors.NUMBER),
            AttributesDescriptor("Operator", AnttColors.OPERATOR),
            AttributesDescriptor("Type name", AnttColors.TYPE),
            AttributesDescriptor("Name", AnttColors.NAME),
            AttributesDescriptor("Declaration", AnttColors.DECLARATION),
            AttributesDescriptor("Variable", AnttColors.VARIABLE),
            AttributesDescriptor("Field", AnttColors.FIELD),
            AttributesDescriptor("Tactic", AnttColors.TACTIC),
            AttributesDescriptor("Hole", AnttColors.HOLE),
            AttributesDescriptor("Brackets", AnttColors.BRACKETS),
            AttributesDescriptor("Punctuation", AnttColors.PUNCTUATION),
        )
    }
}

/** Colors names by what they stand for, as far as the file itself tells. It is also for AnTT in Rattle's clauses. */
class AnttAnnotator : Annotator {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        val key = when (element.elementType) {
            AnttElements.DECLARED_NAME -> declarationColor(element as NamedElement)
            AnttElements.BINDER, AnttElements.REFERENCE -> nameColor(element)
            else -> null
        } ?: return
        holder.newSilentAnnotation(HighlightSeverity.INFORMATION).textAttributes(key).create()
    }

    private fun declarationColor(name: NamedElement) = when {
        name.declaration.parent.elementType === AnttElements.RECORD -> AnttColors.FIELD
        name.text[0].isUpperCase() -> null
        else -> AnttColors.DECLARATION
    }

    private fun nameColor(name: PsiElement): TextAttributesKey? {
        if (name.firstChild.elementType === AnttTokens.OPERATOR) return null
        AnttScope.variable(name)?.let { return if (it.kind == Kind.ANTT_BINDER) AnttColors.VARIABLE else RattleAnnotator.variableColor(it) }
        // The name at the start of an equation, or a constructor
        if (name.elementType === AnttElements.BINDER) return if (name.parent.firstChild == name && name.parent.parent.elementType === AnttElements.CLAUSE) AnttColors.DECLARATION else null
        return when {
            name.parent.elementType === AnttElements.IMPORT -> null
            name.prevSibling.elementType === AnttTokens.DOT -> if (startsWithVariable(name)) AnttColors.FIELD else null
            name.nextSibling.elementType !== AnttTokens.DOT && name.text in TACTICS -> AnttColors.TACTIC
            else -> null
        }
    }

    /** Whether it is of `x.a.b` with a variable `x`, or of `(..).a`, and not of a module's path. */
    private fun startsWithVariable(name: PsiElement): Boolean {
        var first = name
        var length = 0
        while (first.prevSibling.elementType === AnttTokens.DOT) {
            if (length++ > MAX_PATH) return false
            first = first.prevSibling.prevSibling ?: return false
        }
        return first.elementType === AnttElements.BLOCK || first.elementType === AnttElements.REFERENCE && (AnttScope.variable(first) != null || first.text in RESULTS)
    }

    private companion object {
        const val MAX_PATH = 50

        /** Those that section 3 of AnTT's `docs/primer.md` lists. They are no reserved words. */
        val TACTICS = setOf("rw", "rw⁻¹", "simp", "search", "grw", "cc", "omega", "grind", "grind_qf", "hlevel", "assumption", "reify", "first_of")
        /** What a clause in Rattle calls what isn't named in the code. */
        val RESULTS = setOf("result", "self")
    }
}
