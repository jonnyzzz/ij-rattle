package com.jonnyzzz.rattle

import com.intellij.lang.Language
import com.intellij.openapi.fileTypes.LanguageFileType
import com.intellij.openapi.util.IconLoader
import javax.swing.Icon

object RattleLanguage : Language("Rattle") {
    private fun readResolve(): Any = RattleLanguage
}

object RattleFileType : LanguageFileType(RattleLanguage) {
    override fun getName(): String = "Rattle"
    override fun getDescription(): String = "Rattle source file"
    override fun getDefaultExtension(): String = "rt"
    override fun getIcon(): Icon = RattleIcons.RATTLE
}

object RattleIcons {
    @JvmField val RATTLE: Icon = IconLoader.getIcon("/icons/rattle.svg", RattleIcons::class.java)
    @JvmField val ANTT: Icon = IconLoader.getIcon("/icons/antt.svg", RattleIcons::class.java)
}
