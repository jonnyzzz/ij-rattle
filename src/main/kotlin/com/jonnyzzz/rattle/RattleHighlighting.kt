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
import com.jonnyzzz.rattle.psi.Kind
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.RattleScope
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
    @JvmField val TYPE_PARAMETER = createTextAttributesKey("RATTLE_TYPE_PARAMETER", TYPE)
    @JvmField val PRIMITIVE_TYPE = createTextAttributesKey("RATTLE_PRIMITIVE_TYPE", KEYWORD)
    @JvmField val FUNCTION_CALL = createTextAttributesKey("RATTLE_FUNCTION_CALL", Defaults.FUNCTION_CALL)
    @JvmField val VARIABLE = createTextAttributesKey("RATTLE_VARIABLE", Defaults.LOCAL_VARIABLE)
    @JvmField val MUTABLE_VARIABLE = createTextAttributesKey("RATTLE_MUTABLE_VARIABLE", Defaults.REASSIGNED_LOCAL_VARIABLE)
    @JvmField val PARAMETER = createTextAttributesKey("RATTLE_PARAMETER", Defaults.PARAMETER)
    @JvmField val FIELD = createTextAttributesKey("RATTLE_FIELD", Defaults.INSTANCE_FIELD)
    @JvmField val CONSTANT = createTextAttributesKey("RATTLE_CONSTANT", Defaults.CONSTANT)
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

/** Colors names by what they stand for, as far as the file itself tells. */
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
        val parent = name.parent
        if (parent is NamedElement) return variableColor(parent) ?: when (parent.kind) {
            Kind.FUNCTION -> RattleColors.FUNCTION
            Kind.FIELD, Kind.GHOST -> RattleColors.FIELD
            Kind.VARIANT, Kind.CONSTANT -> RattleColors.CONSTANT
            Kind.MACRO -> RattleColors.MACRO
            Kind.MODULE -> null
            else -> RattleColors.TYPE
        }

        val text = name.text
        val next = PsiTreeUtil.skipWhitespacesAndCommentsForward(parent)
        val before = PsiTreeUtil.skipWhitespacesAndCommentsBackward(parent)
        val isCalled = next?.text?.startsWith("(") == true
        return when {
            next.elementType === RattleTokens.BANG -> RattleColors.MACRO
            before.elementType === RattleTokens.DOT -> if (isCalled || next?.text == "::") RattleColors.FUNCTION_CALL else RattleColors.FIELD
            before?.text != "::" && next?.text != "::" && next.elementType !== RattleTokens.COLON ->
                RattleScope.variables(parent).firstOrNull { it.name == text }?.let(::variableColor) ?: nameColor(text, isCalled)
            next.elementType === RattleTokens.COLON && text[0].isLowerCase() -> RattleColors.FIELD
            // `where T: Send`, or `T::Item`
            before?.text != "::" && RattleScope.variables(parent).any { it.kind == Kind.TYPE_PARAMETER && it.name == text } -> RattleColors.TYPE_PARAMETER
            else -> nameColor(text, isCalled)
        }
    }

    private fun nameColor(text: String, isCalled: Boolean): TextAttributesKey? = when {
        text in PRIMITIVE_TYPES -> RattleColors.PRIMITIVE_TYPE
        // `Vec` and `T`, but not `MAX_LEN`
        text[0] in 'A'..'Z' -> if (text.length == 1 || text.any { it in 'a'..'z' }) RattleColors.TYPE else RattleColors.CONSTANT
        isCalled -> RattleColors.FUNCTION_CALL
        else -> null
    }

    companion object {
        private val PRIMITIVE_TYPES = setOf(
            "u8", "u16", "u32", "u64", "u128", "usize", "i8", "i16", "i32", "i64", "i128", "isize", "f32", "f64", "bool", "char", "str",
        )

        /** The color of a variable or a type parameter, also where AnTT mentions it. */
        fun variableColor(variable: NamedElement): TextAttributesKey? = when (variable.kind) {
            Kind.TYPE_PARAMETER -> RattleColors.TYPE_PARAMETER
            Kind.BINDING -> when {
                PsiTreeUtil.skipWhitespacesAndCommentsBackward(variable)?.text == "mut" -> RattleColors.MUTABLE_VARIABLE
                isParameter(variable) -> RattleColors.PARAMETER
                else -> RattleColors.VARIABLE
            }
            else -> null
        }

        private fun isParameter(variable: PsiElement): Boolean {
            val pattern = PsiTreeUtil.findFirstParent(variable) { it.elementType === RattleElements.PATTERN } ?: return false
            return pattern.parent.elementType === RattleElements.BLOCK && pattern.parent.parent.elementType === RattleElements.FUNCTION
                // `|x, y|`
                || PsiTreeUtil.skipWhitespacesAndCommentsBackward(pattern)?.text.let { it == "|" || it == "," }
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
        pub struct <type>Stack</type><'a, <tp>T</tp>> {
            <field>items</field>: &'a mut [<tp>T</tp>],
            ghost <field>small</field>: { length items ≤ 0xff }, /* an invariant */
        }

        impl<'a, <tp>T</tp>> <type>Stack</type><'a, <tp>T</tp>> {
            <attr>#[never_panics]</attr>
            pub fn <fn>pop</fn>(&mut self) -> <tp>T</tp>
                requires { 0 < length self.old }
                ensures { self.old ≡ self.new ++ [ result ] }
            {
                <macro>println</macro>!("{} left", self.<field>len</field> - 1); // not in total code
                self.<call>take</call>('x', 1.5e-3)
            }

            fn <fn>skip</fn>(&mut self, <param>count</param>: <prim>usize</prim>) {
                let mut <mut>left</mut> = <param>count</param>;
                while <mut>left</mut> > 0 {
                    let <var>step</var> = <const>MAX_STEP</const>;
                    <mut>left</mut> -= <var>step</var>;
                }
            }
        }
    """.trimIndent()

    private companion object {
        val TAGS = mapOf(
            "attr" to RattleColors.ATTRIBUTE,
            "type" to RattleColors.TYPE,
            "fn" to RattleColors.FUNCTION,
            "macro" to RattleColors.MACRO,
            "tp" to RattleColors.TYPE_PARAMETER,
            "prim" to RattleColors.PRIMITIVE_TYPE,
            "call" to RattleColors.FUNCTION_CALL,
            "var" to RattleColors.VARIABLE,
            "mut" to RattleColors.MUTABLE_VARIABLE,
            "param" to RattleColors.PARAMETER,
            "field" to RattleColors.FIELD,
            "const" to RattleColors.CONSTANT,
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
            AttributesDescriptor("Type parameter", RattleColors.TYPE_PARAMETER),
            AttributesDescriptor("Primitive type", RattleColors.PRIMITIVE_TYPE),
            AttributesDescriptor("Function call", RattleColors.FUNCTION_CALL),
            AttributesDescriptor("Variables//Variable", RattleColors.VARIABLE),
            AttributesDescriptor("Variables//Mutable variable", RattleColors.MUTABLE_VARIABLE),
            AttributesDescriptor("Variables//Parameter", RattleColors.PARAMETER),
            AttributesDescriptor("Variables//Field", RattleColors.FIELD),
            AttributesDescriptor("Constant or variant", RattleColors.CONSTANT),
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
