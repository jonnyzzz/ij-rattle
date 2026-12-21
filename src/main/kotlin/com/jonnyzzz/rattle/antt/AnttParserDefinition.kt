package com.jonnyzzz.rattle.antt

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
import com.jonnyzzz.rattle.BracketParser

object AnttElements {
    @JvmField val FILE = IFileElementType(AnttLanguage)
    @JvmField val BLOCK = IElementType("ANTT_BLOCK", AnttLanguage)
}

class AnttFile(viewProvider: FileViewProvider) : PsiFileBase(viewProvider, AnttLanguage) {
    override fun getFileType(): FileType = AnttFileType
}

class AnttParserDefinition : ParserDefinition {
    override fun createLexer(project: Project?): Lexer = AnttLexer()
    override fun createParser(project: Project?): PsiParser = BracketParser(AnttElements.BLOCK)
    override fun getFileNodeType(): IFileElementType = AnttElements.FILE
    override fun getCommentTokens(): TokenSet = AnttTokens.COMMENTS
    override fun getStringLiteralElements(): TokenSet = AnttTokens.STRINGS
    override fun createElement(node: ASTNode): PsiElement = ASTWrapperPsiElement(node)
    override fun createFile(viewProvider: FileViewProvider): PsiFile = AnttFile(viewProvider)
}
