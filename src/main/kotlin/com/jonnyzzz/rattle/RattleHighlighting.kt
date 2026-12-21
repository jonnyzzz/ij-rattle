package com.jonnyzzz.rattle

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
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import com.jonnyzzz.rattle.antt.AnttSyntaxHighlighter
import javax.swing.Icon

object RattleColors {
    @JvmField val LINE_COMMENT = createTextAttributesKey("RATTLE_LINE_COMMENT", Defaults.LINE_COMMENT)
    @JvmField val BLOCK_COMMENT = createTextAttributesKey("RATTLE_BLOCK_COMMENT", Defaults.BLOCK_COMMENT)
    @JvmField val DOC_COMMENT = createTextAttributesKey("RATTLE_DOC_COMMENT", Defaults.DOC_COMMENT)
    @JvmField val KEYWORD = createTextAttributesKey("RATTLE_KEYWORD", Defaults.KEYWORD)
    @JvmField val CLAUSE_KEYWORD = createTextAttributesKey("RATTLE_CLAUSE_KEYWORD", KEYWORD)
    @JvmField val IDENTIFIER = createTextAttributesKey("RATTLE_IDENTIFIER", Defaults.IDENTIFIER)
    @JvmField val FUNCTION = createTextAttributesKey("RATTLE_FUNCTION", Defaults.FUNCTION_DECLARATION)
    @JvmField val TYPE = createTextAttributesKey("RATTLE_TYPE", Defaults.CLASS_NAME)
    @JvmField val MACRO = createTextAttributesKey("RATTLE_MACRO", Defaults.STATIC_METHOD)
    @JvmField val ATTRIBUTE = createTextAttributesKey("RATTLE_ATTRIBUTE", Defaults.METADATA)
    @JvmField val LIFETIME = createTextAttributesKey("RATTLE_LIFETIME", Defaults.LABEL)
    @JvmField val STRING = createTextAttributesKey("RATTLE_STRING", Defaults.STRING)
    @JvmField val NUMBER = createTextAttributesKey("RATTLE_NUMBER", Defaults.NUMBER)
    @JvmField val OPERATOR = createTextAttributesKey("RATTLE_OPERATOR", Defaults.OPERATION_SIGN)
    @JvmField val BRACES = createTextAttributesKey("RATTLE_BRACES", Defaults.BRACES)
    @JvmField val PARENTHESES = createTextAttributesKey("RATTLE_PARENTHESES", Defaults.PARENTHESES)
    @JvmField val BRACKETS = createTextAttributesKey("RATTLE_BRACKETS", Defaults.BRACKETS)
    @JvmField val COMMA = createTextAttributesKey("RATTLE_COMMA", Defaults.COMMA)
    @JvmField val SEMICOLON = createTextAttributesKey("RATTLE_SEMICOLON", Defaults.SEMICOLON)
    @JvmField val DOT = createTextAttributesKey("RATTLE_DOT", Defaults.DOT)
}

class RattleSyntaxHighlighter : SyntaxHighlighterBase() {
    private val antt = AnttSyntaxHighlighter()

    override fun getHighlightingLexer(): Lexer = RattleLexer()

    override fun getTokenHighlights(type: IElementType): Array<TextAttributesKey> {
        val key = when (type) {
            RattleTokens.LINE_COMMENT -> RattleColors.LINE_COMMENT
            RattleTokens.BLOCK_COMMENT -> RattleColors.BLOCK_COMMENT
            RattleTokens.DOC_COMMENT -> RattleColors.DOC_COMMENT
            RattleTokens.KEYWORD -> RattleColors.KEYWORD
            RattleTokens.CLAUSE_KEYWORD -> RattleColors.CLAUSE_KEYWORD
            RattleTokens.IDENTIFIER -> RattleColors.IDENTIFIER
            RattleTokens.LIFETIME -> RattleColors.LIFETIME
            RattleTokens.STRING, RattleTokens.CHAR -> RattleColors.STRING
            RattleTokens.NUMBER -> RattleColors.NUMBER
            RattleTokens.OPERATOR, RattleTokens.BANG, RattleTokens.POUND, RattleTokens.COLON -> RattleColors.OPERATOR
            RattleTokens.LBRACE, RattleTokens.RBRACE -> RattleColors.BRACES
            RattleTokens.LPAREN, RattleTokens.RPAREN -> RattleColors.PARENTHESES
            RattleTokens.LBRACKET, RattleTokens.RBRACKET -> RattleColors.BRACKETS
            RattleTokens.COMMA -> RattleColors.COMMA
            RattleTokens.SEMICOLON -> RattleColors.SEMICOLON
            RattleTokens.DOT -> RattleColors.DOT
            TokenType.BAD_CHARACTER -> HighlighterColors.BAD_CHARACTER
            else -> return antt.getTokenHighlights(type)
        }
        return pack(key)
    }
}

class RattleSyntaxHighlighterFactory : SyntaxHighlighterFactory() {
    override fun getSyntaxHighlighter(project: Project?, file: VirtualFile?): SyntaxHighlighter = RattleSyntaxHighlighter()
}

/** Colors what depends on the names' places. */
class RattleAnnotator : Annotator {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        val key = when {
            element.elementType === RattleElements.ATTRIBUTE -> RattleColors.ATTRIBUTE
            element.elementType === RattleTokens.IDENTIFIER -> identifierColor(element)
            else -> null
        } ?: return
        holder.newSilentAnnotation(HighlightSeverity.INFORMATION).textAttributes(key).create()
    }

    private fun identifierColor(name: PsiElement): TextAttributesKey? {
        if (PsiTreeUtil.findFirstParent(name) { it.elementType === RattleElements.ATTRIBUTE } != null) return null
        val text = name.text
        return when {
            name.parent.elementType === RattleElements.FUNCTION -> RattleColors.FUNCTION
            PsiTreeUtil.skipWhitespacesAndCommentsForward(name.parent).elementType === RattleTokens.BANG -> RattleColors.MACRO
            // `Vec` and `T`, but not `MAX_LEN`
            text[0] in 'A'..'Z' && (text.length == 1 || text.any { it in 'a'..'z' }) -> RattleColors.TYPE
            else -> null
        }
    }
}

class RattleColorSettingsPage : ColorSettingsPage {
    override fun getDisplayName(): String = "Rattle"
    override fun getIcon(): Icon = RattleIcons.RATTLE
    override fun getHighlighter(): SyntaxHighlighter = RattleSyntaxHighlighter()
    override fun getAttributeDescriptors(): Array<AttributesDescriptor> = DESCRIPTORS
    override fun getColorDescriptors(): Array<ColorDescriptor> = ColorDescriptor.EMPTY_ARRAY
    override fun getAdditionalHighlightingTagToDescriptorMap(): Map<String, TextAttributesKey> = TAGS

    override fun getDemoText(): String = """
        //! A growable array.
        <attr>#![total]</attr>

        ghost { from std.List use map };

        /// A contract sees it as the list of its elements.
        <attr>#[derive(Drop)]</attr>
        pub struct <type>Stack</type><'a, <type>T</type>> {
            items: &'a mut [<type>T</type>],
            ghost small: { length items ≤ 0xff }, /* an invariant */
        }

        impl<'a, <type>T</type>> <type>Stack</type><'a, <type>T</type>> {
            <attr>#[never_panics]</attr>
            pub fn <fn>pop</fn>(&mut self) -> <type>T</type>
                requires { 0 < length self.old }
                ensures { self.old ≡ self.new ++ [ result ] }
            {
                <macro>println</macro>!("{} left", self.len - 1); // not in total code
                self.take('x', 1.5e-3)
            }
        }
    """.trimIndent()

    private companion object {
        val TAGS = mapOf(
            "attr" to RattleColors.ATTRIBUTE,
            "type" to RattleColors.TYPE,
            "fn" to RattleColors.FUNCTION,
            "macro" to RattleColors.MACRO,
        )
        val DESCRIPTORS = arrayOf(
            AttributesDescriptor("Comments//Line comment", RattleColors.LINE_COMMENT),
            AttributesDescriptor("Comments//Block comment", RattleColors.BLOCK_COMMENT),
            AttributesDescriptor("Comments//Documentation", RattleColors.DOC_COMMENT),
            AttributesDescriptor("Keyword", RattleColors.KEYWORD),
            AttributesDescriptor("Contract keyword", RattleColors.CLAUSE_KEYWORD),
            AttributesDescriptor("Identifier", RattleColors.IDENTIFIER),
            AttributesDescriptor("Function declaration", RattleColors.FUNCTION),
            AttributesDescriptor("Type name", RattleColors.TYPE),
            AttributesDescriptor("Macro call", RattleColors.MACRO),
            AttributesDescriptor("Attribute", RattleColors.ATTRIBUTE),
            AttributesDescriptor("Lifetime", RattleColors.LIFETIME),
            AttributesDescriptor("String", RattleColors.STRING),
            AttributesDescriptor("Number", RattleColors.NUMBER),
            AttributesDescriptor("Braces and operators//Operator", RattleColors.OPERATOR),
            AttributesDescriptor("Braces and operators//Braces", RattleColors.BRACES),
            AttributesDescriptor("Braces and operators//Parentheses", RattleColors.PARENTHESES),
            AttributesDescriptor("Braces and operators//Brackets", RattleColors.BRACKETS),
            AttributesDescriptor("Braces and operators//Comma", RattleColors.COMMA),
            AttributesDescriptor("Braces and operators//Semicolon", RattleColors.SEMICOLON),
            AttributesDescriptor("Braces and operators//Dot", RattleColors.DOT),
        )
    }
}
