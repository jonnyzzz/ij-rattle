package com.jonnyzzz.rattle

import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiPolyVariantReference
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.PsiTestUtil
import java.nio.file.Files

/** Rattle's `library/std` is full of links to files in `library/third_party`, and each file must count once. */
class LinkedFilesTest : HeavyPlatformTestCase() {
    fun testLinkedFileCountsOnce() {
        val root = createTempDir("rattle").toPath()
        fun write(path: String, text: String) = root.resolve(path).also { Files.createDirectories(it.parent) }.let { Files.writeString(it, text) }
        write("library/std/BUILD.bazel", "rattle_library(name = \"std\")")
        write("library/std/src/lib.rt", "pub mod sync;")
        val target = write("library/third_party/rust/std/src/sync.rt", "pub struct Arc {}\nimpl Arc { pub fn count(&self) {} }")
        Files.createSymbolicLink(root.resolve("library/std/src/sync.rt"), target)
        write("app/BUILD.bazel", "rattle_binary(name = \"app\")")
        val code = "use std::sync::Arc;\nfn f(a: Arc) { a.count(); b.count() }"
        write("app/src/main.rt", code)

        val folder: VirtualFile = VfsUtil.findFile(root, true)!!
        VfsUtil.markDirtyAndRefresh(false, true, true, folder)
        PsiTestUtil.addContentRoot(module, folder)
        IndexingTestUtil.waitUntilIndexesAreReady(project)

        val file = psiManager.findFile(folder.findFileByRelativePath("app/src/main.rt")!!)!!
        for (offset in listOf(code.indexOf("Arc;"), code.indexOf("a.count") + 2, code.indexOf("b.count") + 2)) {
            val found = (file.findReferenceAt(offset) as PsiPolyVariantReference).multiResolve(false).map { VfsUtil.getRelativePath(it.element!!.containingFile.virtualFile, folder) }
            assertEquals("At $offset", listOf("library/std/src/sync.rt"), found)
        }
    }
}
