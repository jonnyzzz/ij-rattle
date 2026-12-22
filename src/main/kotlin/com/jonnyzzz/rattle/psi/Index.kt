package com.jonnyzzz.rattle.psi

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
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
import com.intellij.util.io.IOUtil
import com.intellij.util.io.KeyDescriptor
import com.jonnyzzz.rattle.RattleFileType
import com.jonnyzzz.rattle.antt.AnttDeclarations
import com.jonnyzzz.rattle.antt.AnttFileType
import java.io.DataInput
import java.io.DataOutput

/**
 * A declaration, with all that choosing between those of the same name takes. A big project declares a name such as
 * `new` in hundreds of files, so none of them may be parsed for that.
 *
 * @property path the name in the code that a build generates, such as `impl-UnOp-eval`, or nothing in AnTT
 */
data class Declaration(val offset: Int, val kind: Kind, val container: String?, val path: String, val isField: Boolean)

class Place(val file: VirtualFile, val declaration: Declaration) {
    fun element(manager: PsiManager): NamedElement? {
        val source = manager.findFile(file) ?: return null
        return PsiTreeUtil.getParentOfType(source.findElementAt(declaration.offset), NamedElement::class.java)
            ?.takeIf { it.kind == declaration.kind && it.textOffset == declaration.offset }
    }
}

/** Where each file declares each name. */
class DeclarationIndex : FileBasedIndexExtension<String, List<Declaration>>() {
    override fun getName(): ID<String, List<Declaration>> = NAME
    override fun getVersion(): Int = 4
    override fun dependsOnFileContent(): Boolean = true
    override fun getInputFilter(): FileBasedIndex.InputFilter = DefaultFileTypeSpecificInputFilter(RattleFileType, AnttFileType)
    override fun getKeyDescriptor(): KeyDescriptor<String> = EnumeratorStringDescriptor.INSTANCE

    override fun getValueExternalizer(): DataExternalizer<List<Declaration>> = object : DataExternalizer<List<Declaration>> {
        override fun save(out: DataOutput, value: List<Declaration>) = DataInputOutputUtil.writeSeq(out, value) {
            DataInputOutputUtil.writeINT(out, it.offset)
            out.writeByte(it.kind.ordinal)
            out.writeBoolean(it.isField)
            IOUtil.writeUTF(out, it.container.orEmpty())
            IOUtil.writeUTF(out, it.path)
        }

        override fun read(input: DataInput): List<Declaration> = DataInputOutputUtil.readSeq(input) {
            val offset = DataInputOutputUtil.readINT(input)
            val kind = Kind.entries[input.readByte().toInt()]
            val isField = input.readBoolean()
            Declaration(offset, kind, IOUtil.readUTF(input).ifEmpty { null }, IOUtil.readUTF(input), isField)
        }
    }

    override fun getIndexer(): DataIndexer<String, List<Declaration>, FileContent> = DataIndexer { content ->
        if (content.fileType === AnttFileType) {
            AnttDeclarations.find(content.contentAsText).groupBy({ it.name }, { Declaration(it.offset, Kind.ANTT_NAME, null, "", it.isField) })
        } else {
            PsiTreeUtil.findChildrenOfType(content.psiFile, NamedElement::class.java).filter { !it.kind.isLocal && it.name != null }.groupBy(
                { it.name!! },
                { Declaration(it.textOffset, it.kind, it.container, Crate.pathInFile(it).orEmpty(), it.kind == Kind.FIELD) },
            )
        }
    }

    companion object {
        val NAME: ID<String, List<Declaration>> = ID.create("com.jonnyzzz.rattle.declarations")

        fun places(name: String, scope: GlobalSearchScope, accepts: (Place) -> Boolean = { true }): List<Place> {
            val places = mutableListOf<Place>()
            FileBasedIndex.getInstance().processValues(NAME, name, null, { file, found ->
                found.mapTo(places) { Place(file, it) }
                true
            }, scope)
            return places.filter(accepts)
        }

        fun find(name: String, project: Project, scope: GlobalSearchScope, accepts: (Place) -> Boolean = { true }): List<NamedElement> {
            val manager = PsiManager.getInstance(project)
            return places(name, scope, accepts).mapNotNull { it.element(manager) }
        }

        fun names(project: Project): Collection<String> = FileBasedIndex.getInstance().getAllKeys(NAME, project)

        /** What a file declares, by name. */
        fun declarations(file: VirtualFile, project: Project): Map<String, List<Declaration>> = FileBasedIndex.getInstance().getFileData(NAME, file, project)

        /** Changes with the declarations of the project, and not with the rest of the code. */
        fun tracker(project: Project) = ModificationTracker { FileBasedIndex.getInstance().getIndexModificationStamp(NAME, project) }
    }
}

/** The names of crates, from their `BUILD.bazel`, and of AnTT's libraries, from their `antt-project.json`. */
class LibraryIndex : ScalarIndexExtension<String>() {
    override fun getName(): ID<String, Void> = NAME
    override fun getVersion(): Int = 2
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
        private val CRATE = Regex("""\b(?:rattle_library|rattle_binary|program_test|theorem_test|joined_test)\(\s*name\s*=\s*"([^".]+)""")
        private val LIBRARY = Regex(""""name"\s*:\s*"([^"]+)"""")

        fun files(name: String, project: Project): Collection<VirtualFile> =
            FileBasedIndex.getInstance().getContainingFiles(NAME, name, GlobalSearchScope.allScope(project))

        /** The folders of the crates with this name. */
        fun crates(name: String, project: Project): List<VirtualFile> = files(name, project).filter { it.name == "BUILD.bazel" }.map { it.parent }

        /** Those of them that are nearest to [from], since many tests have a crate called `app`. */
        fun crates(name: String, from: PsiElement): List<VirtualFile> {
            val all = crates(name, from.project)
            val file = from.containingFile.originalFile.virtualFile
            if (all.size < 2 || file == null) return all
            val distances = all.groupBy { crate -> generateSequence(file.parent) { it.parent }.indexOfFirst { VfsUtilCore.isAncestor(it, crate, false) } }
            return distances.filterKeys { it >= 0 }.minByOrNull { it.key }?.value ?: all
        }
    }
}
