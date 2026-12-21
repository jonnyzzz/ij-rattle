package com.jonnyzzz.rattle.antt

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
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.jonnyzzz.rattle.RattleIcons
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
    override fun getAdditionalHighlightingTagToDescriptorMap(): Map<String, TextAttributesKey>? = null

    override fun getDemoText(): String = """
        {- Lists, and
           their length -}
        from Prim.Native.Nat use ℕ, ◌+◌
        from std.Logic use ◌≡◌, refl

        infixr 5 ◌∷◌
        data List {ℓ} (A : Type ℓ) : Type ℓ where
          []  : List A
          ◌∷◌ : A → List A → List A

        abbrev pub length {ℓ} : {A : Type ℓ} → List A → ℕ
        length = elim [ [] ↦ 0 | _ ∷ (_ → n) ↦ n + 1 ]

        -- Still to be proved
        example : length [ b'a', 0x1f ] ≡ 2
        example = ?
    """.trimIndent()

    private companion object {
        val DESCRIPTORS = arrayOf(
            AttributesDescriptor("Comments//Line comment", AnttColors.LINE_COMMENT),
            AttributesDescriptor("Comments//Block comment", AnttColors.BLOCK_COMMENT),
            AttributesDescriptor("Keyword", AnttColors.KEYWORD),
            AttributesDescriptor("Text", AnttColors.STRING),
            AttributesDescriptor("Number", AnttColors.NUMBER),
            AttributesDescriptor("Operator", AnttColors.OPERATOR),
            AttributesDescriptor("Type name", AnttColors.TYPE),
            AttributesDescriptor("Name", AnttColors.NAME),
            AttributesDescriptor("Hole", AnttColors.HOLE),
            AttributesDescriptor("Brackets", AnttColors.BRACKETS),
            AttributesDescriptor("Punctuation", AnttColors.PUNCTUATION),
        )
    }
}
