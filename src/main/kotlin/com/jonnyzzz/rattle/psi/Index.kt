package com.jonnyzzz.rattle.psi

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.indexing.DataIndexer
import com.intellij.util.indexing.DefaultFileTypeSpecificInputFilter
import com.intellij.util.indexing.FileBasedIndex
import com.intellij.util.indexing.FileBasedIndexExtension
import com.intellij.util.indexing.FileContent
import com.intellij.util.indexing.ID
import com.intellij.util.indexing.ScalarIndexExtension
import com.intellij.util.io.DataExternalizer
import com.intellij.util.io.DataInputOutputUtil
import com.intellij.util.io.EnumeratorStringDescriptor
import com.intellij.util.io.KeyDescriptor
import com.jonnyzzz.rattle.RattleFileType
import com.jonnyzzz.rattle.antt.AnttFileType
import java.io.DataInput
import java.io.DataOutput

/** Where each file declares each name. */
class DeclarationIndex : FileBasedIndexExtension<String, List<Int>>() {
    override fun getName(): ID<String, List<Int>> = NAME
    override fun getVersion(): Int = 1
    override fun dependsOnFileContent(): Boolean = true
    override fun getInputFilter(): FileBasedIndex.InputFilter = DefaultFileTypeSpecificInputFilter(RattleFileType, AnttFileType)
    override fun getKeyDescriptor(): KeyDescriptor<String> = EnumeratorStringDescriptor.INSTANCE

    override fun getValueExternalizer(): DataExternalizer<List<Int>> = object : DataExternalizer<List<Int>> {
        override fun save(out: DataOutput, value: List<Int>) = DataInputOutputUtil.writeSeq(out, value) { DataInputOutputUtil.writeINT(out, it) }
        override fun read(input: DataInput): List<Int> = DataInputOutputUtil.readSeq(input) { DataInputOutputUtil.readINT(input) }
    }

    override fun getIndexer(): DataIndexer<String, List<Int>, FileContent> = DataIndexer { content ->
        PsiTreeUtil.findChildrenOfType(content.psiFile, NamedElement::class.java)
            .filter { !it.kind.isLocal && it.name != null }
            .groupBy({ it.name!! }, { it.textOffset })
    }

    companion object {
        val NAME: ID<String, List<Int>> = ID.create("com.jonnyzzz.rattle.declarations")

        fun find(name: String, project: Project, scope: GlobalSearchScope): List<NamedElement> {
            val places = mutableListOf<Pair<VirtualFile, List<Int>>>()
            FileBasedIndex.getInstance().processValues(NAME, name, null, { file, offsets -> places.add(file to offsets); true }, scope)
            val psi = PsiManager.getInstance(project)
            return places.flatMap { (file, offsets) ->
                val source = psi.findFile(file) ?: return@flatMap emptyList()
                offsets.mapNotNull { PsiTreeUtil.getParentOfType(source.findElementAt(it), NamedElement::class.java) }
            }
        }

        fun names(project: Project): Collection<String> = FileBasedIndex.getInstance().getAllKeys(NAME, project)
    }
}

/** The names of crates, from their `BUILD.bazel`, and of AnTT's libraries, from their `antt-project.json`. */
class LibraryIndex : ScalarIndexExtension<String>() {
    override fun getName(): ID<String, Void> = NAME
    override fun getVersion(): Int = 1
    override fun dependsOnFileContent(): Boolean = true
    override fun getKeyDescriptor(): KeyDescriptor<String> = EnumeratorStringDescriptor.INSTANCE
    override fun getInputFilter(): FileBasedIndex.InputFilter =
        FileBasedIndex.InputFilter { it.name == "BUILD.bazel" || it.name == "antt-project.json" }

    override fun getIndexer(): DataIndexer<String, Void, FileContent> = DataIndexer { content ->
        val text = content.contentAsText
        val names = if (content.fileName == "BUILD.bazel") CRATE.findAll(text) else sequenceOf(LIBRARY.find(text)).filterNotNull()
        names.associate { it.groupValues[1] to null }
    }

    companion object {
        val NAME: ID<String, Void> = ID.create("com.jonnyzzz.rattle.libraries")
        private val CRATE = Regex("""\brattle_(?:library|binary)\(\s*name\s*=\s*"([^".]+)""")
        private val LIBRARY = Regex(""""name"\s*:\s*"([^"]+)"""")

        fun files(name: String, project: Project): Collection<VirtualFile> =
            FileBasedIndex.getInstance().getContainingFiles(NAME, name, GlobalSearchScope.allScope(project))

        /** The folders of the crates with this name. */
        fun crates(name: String, project: Project): List<VirtualFile> = files(name, project).filter { it.name == "BUILD.bazel" }.map { it.parent }
    }
}
