package com.jonnyzzz.rattle.antt

import com.intellij.codeInspection.InspectionSuppressor
import com.intellij.codeInspection.SuppressQuickFix
import com.intellij.psi.PsiElement

/** Turns off the IDE's warnings of non-ASCII characters: AnTT's names and operators are made of them, such as `Σ-assoc` and `→`. */
class AnttInspectionSuppressor : InspectionSuppressor {
    override fun isSuppressedFor(element: PsiElement, toolId: String): Boolean = toolId == "NonAsciiCharacters"

    override fun getSuppressActions(element: PsiElement?, toolId: String): Array<SuppressQuickFix> = SuppressQuickFix.EMPTY_ARRAY
}
