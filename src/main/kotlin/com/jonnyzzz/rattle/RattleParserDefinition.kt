package com.jonnyzzz.rattle

import com.intellij.extapi.psi.ASTWrapperPsiElement
import com.intellij.extapi.psi.PsiFileBase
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

object RattleElements {
    @JvmField val FILE = IFileElementType(RattleLanguage)
    @JvmField val BLOCK = IElementType("RATTLE_BLOCK", RattleLanguage)

    /** `#[..]` or `#![..]` */
    @JvmField val ATTRIBUTE = IElementType("RATTLE_ATTRIBUTE", RattleLanguage)
}

class RattleFile(viewProvider: FileViewProvider) : PsiFileBase(viewProvider, RattleLanguage) {
    override fun getFileType(): FileType = RattleFileType
}

class RattleParserDefinition : ParserDefinition {
    override fun createLexer(project: Project?): Lexer = RattleLexer()
    override fun createParser(project: Project?): PsiParser = BracketParser(RattleElements.BLOCK)
    override fun getFileNodeType(): IFileElementType = RattleElements.FILE
    override fun getCommentTokens(): TokenSet = TokenSet.orSet(RattleTokens.COMMENTS, AnttTokens.COMMENTS)
    override fun getStringLiteralElements(): TokenSet = TokenSet.orSet(RattleTokens.STRINGS, AnttTokens.STRINGS)
    override fun createElement(node: ASTNode): PsiElement = ASTWrapperPsiElement(node)
    override fun createFile(viewProvider: FileViewProvider): PsiFile = RattleFile(viewProvider)
}
