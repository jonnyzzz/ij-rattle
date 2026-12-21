package com.jonnyzzz.rattle.features

import com.intellij.lang.cacheBuilder.DefaultWordsScanner
import com.intellij.lang.cacheBuilder.WordsScanner
import com.intellij.lang.findUsages.FindUsagesProvider
import com.intellij.lang.refactoring.NamesValidator
import com.intellij.lexer.Lexer
import com.intellij.openapi.application.QueryExecutorBase
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.util.Condition
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiReference
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.LocalSearchScope
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.psi.tree.TokenSet
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.Processor
import com.jonnyzzz.rattle.RattleFileType
import com.jonnyzzz.rattle.RattleLexer
import com.jonnyzzz.rattle.RattleTokens
import com.jonnyzzz.rattle.antt.AnttFileType
import com.jonnyzzz.rattle.antt.AnttLanguage
import com.jonnyzzz.rattle.antt.AnttLexer
import com.jonnyzzz.rattle.antt.AnttTokens
import com.jonnyzzz.rattle.psi.AnttScope
import com.jonnyzzz.rattle.psi.NamedElement
import com.jonnyzzz.rattle.psi.ReferenceElement
import com.intellij.psi.util.elementType

class SourceUsagesProvider : FindUsagesProvider {
    override fun getWordsScanner(): WordsScanner = DefaultWordsScanner(
        RattleLexer(),
        TokenSet.create(RattleTokens.IDENTIFIER, AnttTokens.NAME, AnttTokens.TYPE_NAME, AnttTokens.OPERATOR),
        TokenSet.orSet(RattleTokens.COMMENTS, AnttTokens.COMMENTS), TokenSet.orSet(RattleTokens.STRINGS, AnttTokens.STRINGS),
    )

    override fun canFindUsagesFor(element: PsiElement): Boolean = element is NamedElement
    override fun getHelpId(element: PsiElement): String? = null
    override fun getType(element: PsiElement): String = (element as? NamedElement)?.kind?.title.orEmpty()
    override fun getDescriptiveName(element: PsiElement): String = (element as? NamedElement)?.name.orEmpty()
    override fun getNodeText(element: PsiElement, useFullName: Boolean): String = getDescriptiveName(element)
}

class AnttUsagesProvider : FindUsagesProvider by SourceUsagesProvider() {
    override fun getWordsScanner(): WordsScanner = DefaultWordsScanner(
        AnttLexer(), TokenSet.create(AnttTokens.NAME, AnttTokens.TYPE_NAME, AnttTokens.OPERATOR), AnttTokens.COMMENTS, AnttTokens.STRINGS,
    )
}

/** Finds the uses of operators, such as `a ++ b` for `◌++◌`, which the IDE's index of words doesn't have. */
class OperatorUsages : QueryExecutorBase<PsiReference, ReferencesSearch.SearchParameters>(true) {
    override fun processQuery(parameters: ReferencesSearch.SearchParameters, consumer: Processor<in PsiReference>) {
        val target = parameters.elementToSearch as? NamedElement ?: return
        val name = target.name ?: return
        if (target.elementType?.language !== AnttLanguage || '◌' !in name && name.any { it.isLetterOrDigit() }) return

        val roots = when (val scope = parameters.effectiveSearchScope) {
            is LocalSearchScope -> scope.scope.asSequence()
            is GlobalSearchScope -> {
                val manager = PsiManager.getInstance(target.project)
                val documents = FileDocumentManager.getInstance()
                val parts = name.split('◌').filter { it.isNotEmpty() }
                (FileTypeIndex.getFiles(AnttFileType, scope).asSequence() + FileTypeIndex.getFiles(RattleFileType, scope))
                    .filter { file ->
                        ProgressManager.checkCanceled()
                        val text = documents.getCachedDocument(file)?.immutableCharSequence ?: VfsUtilCore.loadText(file)
                        // A glob import needn't spell out the operator.
                        name in text || '*' in text && parts.any { it in text }
                    }
                    .mapNotNull { manager.findFile(it) }
            }
            else -> return
        }
        for (root in roots) {
            val complete = PsiTreeUtil.processElements(root) { mention ->
                ProgressManager.checkCanceled()
                if (mention !is ReferenceElement || !AnttScope.matches(mention.text, name)) return@processElements true
                val reference = mention.reference
                !reference.isReferenceTo(target) || consumer.process(reference)
            }
            if (!complete) return
        }
    }
}

class RattleNamesValidator : NamesValidator {
    override fun isKeyword(name: String, project: Project?): Boolean = tokens(RattleLexer(), name) != listOf(RattleTokens.IDENTIFIER)
    override fun isIdentifier(name: String, project: Project?): Boolean = tokens(RattleLexer(), name) == listOf(RattleTokens.IDENTIFIER)
}

class AnttNamesValidator : NamesValidator {
    override fun isKeyword(name: String, project: Project?): Boolean = tokens(AnttLexer(), name) == listOf(AnttTokens.KEYWORD)
    override fun isIdentifier(name: String, project: Project?): Boolean =
        tokens(AnttLexer(), name).singleOrNull().let { it === AnttTokens.NAME || it === AnttTokens.TYPE_NAME }
}

private fun tokens(lexer: Lexer, text: String) = buildList {
    lexer.start(text)
    while (lexer.tokenType != null) {
        add(lexer.tokenType)
        lexer.advance()
    }
}

/** An operator's uses have only a part of its name, so a new name can't just take their place. */
class OperatorRenameVeto : Condition<PsiElement> {
    override fun value(element: PsiElement): Boolean =
        element is NamedElement && element.elementType?.language === AnttLanguage && element.name.orEmpty().let { '◌' in it || it.none(Char::isLetterOrDigit) }
}
