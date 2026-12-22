package com.jonnyzzz.rattle

import com.intellij.codeInsight.codeVision.settings.PlatformCodeVisionIds
import com.intellij.testFramework.utils.codeVision.CodeVisionTestCase

class UsageCountsTest : CodeVisionTestCase() {
    /** In [expected], a line ends with what the editor shows behind it or above it, such as `# 3 usages`. */
    private fun check(name: String, expected: String) {
        val marked = expected.trimIndent().replace(Regex("(?m) # (.*usages?)$")) { "/*<# [${it.groupValues[1]}] #>*/" }
        testProviders(marked, name, PlatformCodeVisionIds.USAGES.key)
    }

    override fun configureFile(fileName: String, sourceText: String) {
        myFixture.openFileInEditor(myFixture.addFileToProject(fileName, sourceText).virtualFile)
    }

    fun testRattle() = check("a.rt", """
        fn twice(x: u8) -> u8 { x } # 2 usages
        fn main() { twice(twice(1)); }
        pub struct Point { left: u8 } # 2 usages
        impl Point {
            pub fn sum(&self) -> u8 { self.left } # 1 usage
        }
        fn use_it(p: Point) { p.sum(); }
    """)

    /** The count belongs to the attributes too, but not to the comment above them. */
    fun testAttributes() = check("a.rt", """
        /// Adds one
        #[total] # 1 usage
        fn next(x: u8) -> u8 { x }
        fn main() { next(1); }
    """)

    fun testAntt() = check("a.antt", """
        pub twice : A → A # 2 usages
        twice x = x

        data Side : Type where # 1 usage
          left right : Side

        f : A
        f = twice (twice a)
    """)

    /** An equation starts with the name that it defines, which is no use of it. A call of itself is one. */
    fun testEquationsAreNoUsages() = check("a.antt", """
        f : A → A
        f a = b
        f c = d

        g : A → A # 1 usage
        g a = g b
    """)

    fun testOtherFiles() {
        myFixture.addFileToProject("c/BUILD.bazel", "rattle_library(name = \"c\")")
        myFixture.addFileToProject("c/src/lib.rt", "fn f()\n    ensures { specs.limit-of ≡ a }\n{}")
        check("c/specs/Lib.antt", "pub limit-of : A # 1 usage\nlimit-of = b")
    }

    fun testUnusedAndOperatorsHaveNone() = check("a.antt", """
        used : A # 1 usage
        unused : A
        f : A
        f = used
        ◌⊕◌ : A → A → A
        a ⊕ b = a ⊕ a
    """)

    /** Otherwise, opening a file with a `new` in it would parse the whole project. */
    fun testCommonNamesHaveNone() {
        for (i in 1..30) myFixture.addFileToProject("m$i.rt", "fn f() { common(); }")
        check("a.rt", "fn common() {}\nfn rare() {} # 1 usage\nfn g() { common(); rare(); }")
    }

    fun testManyUsages() = check("a.rt", "fn f() {} # 100+ usages\nfn g() { ${"f(); ".repeat(150)}}")
}
