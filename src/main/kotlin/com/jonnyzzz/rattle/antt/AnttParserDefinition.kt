package com.jonnyzzz.rattle.antt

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
import com.jonnyzzz.rattle.psi.SourceFile
import com.jonnyzzz.rattle.psi.createPsi

class AnttElementType(debugName: String) : IElementType(debugName, AnttLanguage)

object AnttElements {
    @JvmField val FILE = IFileElementType(AnttLanguage)

    /** Brackets and all that they hold. */
    @JvmField val BLOCK = AnttElementType("BLOCK")

    /** `name : type`, with the equations below it. */
    @JvmField val SIGNATURE = AnttElementType("SIGNATURE")
    @JvmField val DATA = AnttElementType("DATA")
    @JvmField val RECORD = AnttElementType("RECORD")

    /** A `mod` line, and the body that is indented below it. */
    @JvmField val MODULE = AnttElementType("MODULE")
    @JvmField val RULESET = AnttElementType("RULESET")
    @JvmField val FIXITY = AnttElementType("FIXITY")

    /** One signature may declare several, as in `true false : Bool`. */
    @JvmField val DECLARED_NAME = AnttElementType("DECLARED_NAME")

    @JvmField val IMPORT = AnttElementType("IMPORT")
    @JvmField val ALIAS = AnttElementType("ALIAS")
    @JvmField val CLAUSE = AnttElementType("CLAUSE")
    @JvmField val CASE = AnttElementType("CASE")
    @JvmField val LET = AnttElementType("LET")
    @JvmField val PATTERN = AnttElementType("PATTERN")

    /** A name that a term or a pattern binds. In a pattern it may also be a constructor's. */
    @JvmField val BINDER = AnttElementType("BINDER")
    @JvmField val REFERENCE = AnttElementType("REFERENCE")
}

class AnttFile(viewProvider: FileViewProvider) : SourceFile(viewProvider, AnttLanguage) {
    override fun getFileType(): FileType = AnttFileType
}

class AnttParserDefinition : ParserDefinition {
    override fun createLexer(project: Project?): Lexer = AnttLexer()
    override fun createParser(project: Project?): PsiParser = AnttParser()
    override fun getFileNodeType(): IFileElementType = AnttElements.FILE
    override fun getCommentTokens(): TokenSet = AnttTokens.COMMENTS
    override fun getStringLiteralElements(): TokenSet = AnttTokens.STRINGS
    override fun createElement(node: ASTNode): PsiElement = createPsi(node)
    override fun createFile(viewProvider: FileViewProvider): PsiFile = AnttFile(viewProvider)
}
