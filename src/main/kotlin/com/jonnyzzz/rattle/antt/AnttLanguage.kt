package com.jonnyzzz.rattle.antt

import com.intellij.lang.Language
import com.intellij.openapi.fileTypes.LanguageFileType
import com.jonnyzzz.rattle.RattleIcons
import javax.swing.Icon

/** The language of Rattle's contracts and proofs. */
object AnttLanguage : Language("AnTT") {
    private fun readResolve(): Any = AnttLanguage
}

object AnttFileType : LanguageFileType(AnttLanguage) {
    override fun getName(): String = "AnTT"
    override fun getDescription(): String = "AnTT source file"
    override fun getDefaultExtension(): String = "antt"
    override fun getIcon(): Icon = RattleIcons.ANTT
}
