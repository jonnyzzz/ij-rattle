package com.jonnyzzz.rattle

import com.intellij.lang.ASTNode
import com.intellij.lang.ParserDefinition
import com.intellij.lang.PsiParser
import com.intellij.lexer.Lexer
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.TokenSet
import com.jonnyzzz.rattle.antt.AnttTokens
import com.jonnyzzz.rattle.psi.SourceFile
import com.jonnyzzz.rattle.psi.createPsi

class RattleElementType(debugName: String) : IElementType(debugName, RattleLanguage)

object RattleElements {
    @JvmField val FILE = IFileElementType(RattleLanguage)

    /** Brackets and all that they hold. */
    @JvmField val BLOCK = RattleElementType("BLOCK")

    /** `#[..]` or `#![..]` */
    @JvmField val ATTRIBUTE = RattleElementType("ATTRIBUTE")

    @JvmField val FUNCTION = RattleElementType("FUNCTION")
    @JvmField val STRUCT = RattleElementType("STRUCT")
    @JvmField val ENUM = RattleElementType("ENUM")
    @JvmField val TRAIT = RattleElementType("TRAIT")
    @JvmField val IMPL = RattleElementType("IMPL")
    @JvmField val MODULE = RattleElementType("MODULE")
    @JvmField val TYPE_ALIAS = RattleElementType("TYPE_ALIAS")

    /** A `const` or a `static`. */
    @JvmField val CONSTANT = RattleElementType("CONSTANT")
    @JvmField val MACRO = RattleElementType("MACRO")
    @JvmField val FIELD = RattleElementType("FIELD")
    @JvmField val VARIANT = RattleElementType("VARIANT")

    /** A `ghost name: { .. }`, which is a member, a field or a function's parameter. */
    @JvmField val GHOST = RattleElementType("GHOST")
    @JvmField val TYPE_PARAMETER = RattleElementType("TYPE_PARAMETER")

    /** A name that a pattern binds: a parameter or a variable. */
    @JvmField val BINDING = RattleElementType("BINDING")

    @JvmField val USE = RattleElementType("USE")
    @JvmField val GHOST_IMPORT = RattleElementType("GHOST_IMPORT")
    @JvmField val CLAUSE = RattleElementType("CLAUSE")
    @JvmField val PATTERN = RattleElementType("PATTERN")
    @JvmField val LET = RattleElementType("LET")
    @JvmField val CONTROL = RattleElementType("CONTROL")
    @JvmField val ARM = RattleElementType("ARM")
    @JvmField val REFERENCE = RattleElementType("REFERENCE")
}

class RattleFile(viewProvider: FileViewProvider) : SourceFile(viewProvider, RattleLanguage) {
    override fun getFileType(): FileType = RattleFileType
}

class RattleParserDefinition : ParserDefinition {
    override fun createLexer(project: Project?): Lexer = RattleLexer()
    override fun createParser(project: Project?): PsiParser = RattleParser()
    override fun getFileNodeType(): IFileElementType = RattleElements.FILE
    override fun getCommentTokens(): TokenSet = TokenSet.orSet(RattleTokens.COMMENTS, AnttTokens.COMMENTS)
    override fun getStringLiteralElements(): TokenSet = TokenSet.orSet(RattleTokens.STRINGS, AnttTokens.STRINGS)
    override fun createElement(node: ASTNode): PsiElement = createPsi(node)
    override fun createFile(viewProvider: FileViewProvider): PsiFile = RattleFile(viewProvider)
}
