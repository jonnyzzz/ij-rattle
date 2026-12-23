package com.jonnyzzz.rattle

import com.intellij.psi.PsiFile
import com.intellij.psi.PsiPolyVariantReference
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * Follows names through modules, crates and types, as Rattle does. Each case is a small project, where the name behind
 * `<use>` has to lead to the one behind `<def>`, and to nothing else.
 */
class ResolveTest : BasePlatformTestCase() {
    private var count = 0

    private fun check(vararg files: Pair<String, String>) {
        val root = "p${count++}"
        var definition: Pair<PsiFile, Int>? = null
        var use: Pair<PsiFile, Int>? = null
        for ((path, text) in files) {
            val def = text.replace("<use>", "").indexOf("<def>")
            val from = text.replace("<def>", "").indexOf("<use>")
            val file = myFixture.addFileToProject("$root/$path", text.replace("<def>", "").replace("<use>", ""))
            if (def >= 0) definition = file to def
            if (from >= 0) use = file to from
        }
        val (file, offset) = use!!
        val found = (file.findReferenceAt(offset) as? PsiPolyVariantReference)?.multiResolve(false).orEmpty().map { it.element!! }
        fun show(file: PsiFile, offset: Int) = "${file.virtualFile.path.substringAfter("$root/")}: ${file.text.substring(offset).lineSequence().first()}"
        val expected = definition?.let { (target, at) -> show(target, at) }
        assertEquals(files.first { "<use>" in it.second }.second, listOfNotNull(expected), found.map { if (it is PsiFile) show(it, 0) else show(it.containingFile, it.textOffset) })
        // The next case mustn't see this one
        com.intellij.openapi.application.runWriteAction { myFixture.findFileInTempDir(root).delete(this) }
    }

    /** So many types and functions with a name that guessing by the name alone can't find the right one. */
    private fun others(vararg names: String) = (1..20).map { i ->
        (if (i % 2 == 0) "std/src/other$i.rt" else "other$i/src/lib.rt") to names.joinToString("\n") { "pub struct $it {}\nimpl $it { pub fn new() -> $it { $it {} } pub fn get(&self) {} }\npub fn ${it.lowercase()}() {}" }
    }.toTypedArray()

    private fun crate(path: String) = "$path/BUILD.bazel" to "rattle_library(\n    name = \"${path.substringAfterLast('/')}\",\n)"

    // Modules and crates

    /** Files of `library/std` are links to those in `library/third_party/rust/std`, where one may open them too. */
    fun testFileOfACrateInThirdParty() {
        check(crate("library/std"), "library/std/src/lib.rt" to "pub mod fs;\npub mod io;", "library/std/src/io.rt" to "pub struct <def>Error {}",
            "library/third_party/rust/std/src/fs.rt" to "use crate::io::<use>Error;", *others("Error"))
    }

    /** A module of the file comes before a crate that happens to have its name. */
    fun testModuleWithACratesName() {
        val files = arrayOf(crate("app"), crate("file"), "file/src/lib.rt" to "pub fn f() {}", "app/src/file.rt" to "pub struct <def>File {}")
        check(*files, "app/src/lib.rt" to "mod file;\npub use file::<use>File;", *others("File"))
        check(*files, "app/src/lib.rt" to "mod file;\npub use file::File;", "app/src/a.rt" to "use crate::File;\nfn f(a: <use>File) {}", *others("File"))
        // The crate and what it has may share a name
        check(crate("log"), "log/src/lib.rt" to "pub fn <def>log() {}", "a.rt" to "use log::log;\nfn f() { <use>log() }", *others("Log"))
    }

    /** The `(crate)` is no body of the module. */
    fun testModuleOfTheCrate() {
        check(crate("app"), "app/src/lib.rt" to "pub(crate) mod a;\npub use a::File;", "app/src/a.rt" to "pub struct <def>File {}",
            "app/src/b.rt" to "use crate::<use>File;", *others("File"))
        check("a.rt" to "pub(crate) mod a { pub struct <def>File {} }\nuse a::<use>File;", *others("File"))
    }

    /** `::a` is always a crate, also next to a module `a`, as in `std` with its own module `alloc`. */
    fun testPathFromACrate() {
        val files = arrayOf(crate("std"), crate("alloc"), "alloc/src/lib.rt" to "pub mod boxed;", "alloc/src/boxed.rt" to "mod slice;\npub use slice::Slots;", "alloc/src/boxed/slice.rt" to "pub struct <def>Slots {}",
            "std/src/alloc.rt" to "pub struct Other {}", "std/src/lib.rt" to "pub mod alloc;\npub mod boxed;")
        check(*files, "std/src/boxed.rt" to "pub use ::alloc::boxed::*;", "a.rt" to "use std::boxed::<use>Slots;", *others("Slots"))
        check(*files, "std/src/boxed.rt" to "pub use ::alloc::boxed::<use>Slots;", *others("Slots"))
        check(*files, "std/src/boxed.rt" to "mod alloc {}\nfn f(a: ::alloc::boxed::<use>Slots) {}", *others("Slots"))
    }

    fun testFunctionWithTypeArguments() {
        check("a.rt" to "mod a { pub fn <def>size() {} }\nuse a::size;\nfn f() { <use>size::<u8>() }", *others("Size"))
        check("a.rt" to "mod a { pub fn <def>size() {} }\nfn f() { a::<use>size::<u8>() }", *others("Size"))
    }

    /** Most of Rattle's tests are crates by this rule. */
    fun testCrateOfAProgramTest() {
        check("boxes/BUILD.bazel" to "program_test(\n    name = \"boxes\",\n)", "boxes/src/main.rt" to "fn main() {}",
            "boxes/proofs/Through.antt" to "pub <def>through : A", "boxes/proofs/Lib.antt" to "pub from Rattle.boxes.crate.proofs.Through use <use>through")
    }

    fun testReexportedModule() {
        val std = arrayOf(crate("std"), "std/src/lib.rt" to "pub use core::{\n    array, cell,\n};", crate("core"), "core/src/lib.rt" to "pub mod array;\npub mod cell;")
        check(*std, "core/src/cell.rt" to "pub struct <def>Cell {}", "a.rt" to "use std::cell::Cell;\nfn f(a: <use>Cell) {}", *others("Cell"))
        check(*std, "core/src/cell.rt" to "pub struct Cell {}\nimpl Cell { pub fn <def>new() {} }", "a.rt" to "use std::cell::Cell;\nfn f() { Cell::<use>new() }", *others("Cell"))
        check(*std, "core/src/cell.rt" to "pub struct <def>Cell {}", "a.rt" to "fn f(a: std::cell::<use>Cell) {}", *others("Cell"))
    }

    fun testReexportedType() {
        check(crate("std"), "std/src/lib.rt" to "pub mod collections;", "std/src/collections.rt" to "mod hash_map;\npub use hash_map::HashMap;",
            "std/src/collections/hash_map.rt" to "mod map;\npub use map::Map as HashMap;", "std/src/collections/hash_map/map.rt" to "pub struct <def>Map {}",
            "a.rt" to "use std::collections::HashMap;\nfn f(a: <use>HashMap) {}", *others("Map", "HashMap"))
    }

    fun testModuleItself() {
        val std = arrayOf(crate("std"), "std/src/lib.rt" to "pub mod io;")
        check(*std, "std/src/io.rt" to "pub type <def>Result = u8;", "a.rt" to "use std::io::{self, Write};\nfn f() -> io::<use>Result {}", *others("Result"))
        check(*std, "std/src/io.rt" to "pub type <def>Result = u8;", "a.rt" to "use std::io as input;\nfn f() -> input::<use>Result {}", *others("Result"))
    }

    fun testGlobs() {
        check("src/lib.rt" to "mod a;\nuse a::*;\nfn f(x: <use>Cell) {}", "src/a.rt" to "pub struct <def>Cell {}", "BUILD.bazel" to "rattle_library(name = \"own\")", *others("Cell"))
        check("a.rt" to "enum E { <def>Cell }\nuse E::*;\nfn f() { <use>Cell }", *others("Cell"))
    }

    fun testImportInAFunction() {
        check("a.rt" to "mod a { pub struct <def>Cell {} }\nfn f() { use a::Cell; g(<use>Cell) }", *others("Cell"))
    }

    fun testPrelude() {
        val std = arrayOf(crate("std"), "std/src/lib.rt" to "pub mod prelude;", "std/src/prelude.rt" to "pub use crate::string::Text;", crate("core"),
            "core/src/lib.rt" to "pub mod prelude;\npub mod result;\npub mod mem;", "core/src/prelude.rt" to "pub use crate::result::Outcome::{self, Bad, Good};\npub use crate::mem::drop;")
        check(*std, "core/src/result.rt" to "pub enum Outcome { Good, <def>Bad }", "a.rt" to "fn f() { <use>Bad }", *others("Bad"))
        check(*std, "core/src/mem.rt" to "pub fn <def>drop() {}", "a.rt" to "fn f() { <use>drop(1) }", *others("Drop"))
        // The file's own one is nearer
        check(*std, "core/src/result.rt" to "pub enum Outcome { Good, Bad }", "a.rt" to "struct <def>Bad;\nfn f() { <use>Bad }", *others("Bad"))
    }

    fun testPathsInACrate() {
        val files = arrayOf(crate("app"), "app/src/lib.rt" to "mod a;\nmod b;")
        check(*files, "app/src/a.rt" to "pub fn f() {}", "app/src/b.rt" to "pub fn <def>f() {}", "app/src/a/c.rt" to "fn g() { crate::b::<use>f() }")
        check(*files, "app/src/a.rt" to "pub fn <def>f() {}", "app/src/b.rt" to "pub fn f() {}", "app/src/a/c.rt" to "fn g() { super::<use>f() }")
        check(*files, "app/src/a.rt" to "pub fn f() {}", "app/src/b.rt" to "pub fn <def>f() {}", "app/src/a/c.rt" to "fn g() { super::super::b::<use>f() }")
        check("a.rt" to "fn <def>f() {}\nmod m { fn f() {}\nfn g() { super::<use>f() } }")
        check("a.rt" to "fn f() {}\nmod m { fn <def>f() {}\nfn g() { self::<use>f() } }")
        check("a.rt" to "fn f() {}\nmod m { fn <def>f() {}\nfn g() { <use>f() } }")
    }

    /** Many of Rattle's tests have a crate called `app` or `low`. */
    fun testNearestCrateOfThatName() {
        check(crate("x/low"), "x/low/src/lib.rt" to "pub fn f() {}", crate("y/low"), "y/low/src/lib.rt" to "pub fn <def>f() {}",
            crate("y/app"), "y/app/src/main.rt" to "fn main() { low::<use>f() }")
        check(crate("x/low"), "x/low/specs/Lib.antt" to "pub one : A", crate("y/low"), "y/low/specs/Lib.antt" to "pub <def>one : A",
            crate("y/app"), "y/app/proofs/Lib.antt" to "from Rattle.low.specs use <use>one")
    }

    /** Modules that pass on each other's names mustn't hang it. */
    fun testCyclesEnd() {
        check("src/lib.rt" to "mod a;\nmod b;\nuse a::<use>Lost;", "src/a.rt" to "pub use crate::b::*;\npub use crate::b::Lost;", "src/b.rt" to "pub use crate::a::*;\npub use crate::a::Lost;", "BUILD.bazel" to "rattle_library(name = \"own\")")
        check("a.rt" to "use a::a;\nuse b as a;\nuse a as b;\nfn f() { <use>b }")
    }

    // Types and their members

    fun testAssociatedItems() {
        check("a.rt" to "trait T { type <def>Item; }\nfn f<S: T>(a: S::<use>Item) {}", *others("Item"))
        check("a.rt" to "trait T { type <def>Item; }\nfn f<S: T>(a: <S as T>::<use>Item) {}", *others("Item"))
        check("a.rt" to "trait T { type <def>Item; }\nfn f<S: T<<use>Item = u8>>(a: S) {}", *others("Item"))
        check("a.rt" to "trait T { type <def>Item; fn f() -> Self::<use>Item; }", *others("Item"))
        check("a.rt" to "trait T { type Item; }\nimpl T for u8 { type <def>Item = u8; fn f() -> Self::<use>Item {} }", *others("Item"))
    }

    /** A bound may mention what it bounds. */
    fun testBoundsThatMentionThemselves() {
        check("a.rt" to "trait T { type <def>Out; }\nfn f<F: T + Fn() -> F::Out>(a: F::<use>Out) {}", *others("Out"))
        check("a.rt" to "trait T { type <def>Out; }\nfn f<F>(a: F::<use>Out) where F: T<F::Out>, F::Out: T {}", *others("Out"))
        check("a.rt" to "fn f<F: F::Out>(a: F::<use>Out) {}")
    }

    fun testTypeArguments() {
        check("a.rt" to "struct Vec<T>(T);\nimpl<T> Vec<T> { fn <def>from() {} }\nfn f() { Vec::<u8>::<use>from() }", *others("From"))
        check("a.rt" to "struct Vec<T>(T);\nimpl<T> Vec<T> { fn <def>from() {} }\nfn f() { <Vec<Vec<u8>>>::<use>from() }", *others("From"))
    }

    fun testMembersByType() {
        val types = "struct A { b: B }\nstruct B { x: u8 }\nimpl A { fn get(&self) -> B {} }\nimpl B { fn <def>get(&self) {} fn new() -> Self {} }\n"
        for (code in listOf(
            "fn f(b: B) { b.<use>get() }",
            "fn f(b: &mut B) { b.<use>get() }",
            "fn f() { let b: B = g(); b.<use>get() }",
            "fn f() { let b = B::new(); b.<use>get() }",
            "fn f() { let b = B { x: 1 }; b.<use>get() }",
            "fn f() { B::new().<use>get() }",
            "fn f(a: A) { a.b.<use>get() }",
            "fn f(a: A) { a.get().<use>get() }",
            "fn f(b: Box<B>) { b.<use>get() }",
            "static ONE: B = B { x: 1 };\nfn f() { ONE.<use>get() }",
            "impl B { fn f(&self) { self.<use>get() } }",
            "struct P(A, B);\nfn f(p: P) { p.1.<use>get() }",
            "fn f(p: (A, B)) { p.1.<use>get() }",
            "fn f((a, b): (A, B)) { b.<use>get() }",
            "fn f(all: Vec<B>) { all[0].<use>get() }",
            "fn f(all: &[B]) { for b in all { b.<use>get() } }",
            "fn f(b: Option<B>) { if let Some(b) = b { b.<use>get() } }",
            "fn f() { let b = &mut B::new(); b.<use>get() }",
            "fn f() -> Result<B, A> {}\nfn g() { f()?.<use>get() }",
            "fn f() -> Result<B, A> {}\nfn g() { f().unwrap().<use>get() }",
            "impl A { fn f(&self) { self.b.<use>get() } }",
        )) check("a.rt" to types + code, *others("Get"))
    }

    fun testMembersOfBuiltInTypes() {
        check("a.rt" to "impl str { fn <def>get(&self) {} }\nfn f() { \"a\".<use>get() }", *others("Get"))
        check("a.rt" to "impl<T> [T] { fn <def>get(&self) {} }\nfn f(a: &[u8]) { a.<use>get() }", *others("Get"))
        check("a.rt" to "struct Vec<T>(T);\nimpl<T> [T] { fn <def>get(&self) {} }\nfn f(a: Vec<u8>) { a.<use>get() }", *others("Get"))
    }

    /** The library has a slice's methods in types such as `RefSlice`. */
    fun testMembersOfSlicesInTheLibrary() {
        check("b.rt" to "struct RefSlice;\nimpl RefSlice { fn <def>get(self) {} }", "a.rt" to "fn f(a: Vec<u8>) { a.<use>get() }", *others("Get"))
        check("b.rt" to "struct RefStr;\nimpl RefStr { fn <def>get(self) {} }", "a.rt" to "fn f(a: String) { a.<use>get() }", *others("Get"))
    }

    fun testChainOfTraitMethods() {
        check("a.rt" to "trait Each { fn <def>map(self); }\nstruct Iter;\nimpl Each for Iter {}\nstruct A;\nimpl A { fn iter(&self) -> Iter {} }\nfn f(a: A) { a.iter().<use>map() }", *others("Map"))
    }

    /** Of all types that have a `map`, a range has only an iterator's. */
    fun testMembersOfRanges() {
        check("a.rt" to "trait Iterator { fn <def>map(self); }\nfn f() { (0..9).<use>map(a) }", *others("Map"))
        check("a.rt" to "trait Iterator { fn <def>map(self); }\nfn f() -> impl Iterator<Item = u8> {}\nfn g() { f().<use>map(a) }", *others("Map"))
    }

    fun testMethodOfATrait() {
        check("a.rt" to "trait T { fn <def>get(&self) {} }\nstruct A;\nimpl T for A {}\nfn f(a: A) { a.<use>get() }", *others("Get"))
        check("a.rt" to "trait T { fn <def>get(&self) {} }\nfn f<A: T>(a: A) { a.<use>get() }", *others("Get"))
        check("a.rt" to "trait T { fn <def>get(&self) {} }\nfn f(a: &dyn T) { a.<use>get() }", *others("Get"))
    }

    // Variables

    fun testTupleParameter() {
        check("a.rt" to "fn f((<def>a, b): (A, B)) { <use>a }")
        check("a.rt" to "fn f(x: u8, (a, <def>b): (A, B)) { <use>b }")
        check("a.rt" to "fn f(x: u8, &(a, [<def>b, _]): &(A, B)) { <use>b }")
    }

    fun testMacroVariables() {
        check("a.rt" to "macro_rules! m { ($<def>it:ident) => { f($<use>it) }; }")
        check("a.rt" to "macro_rules! m { ($(\$a:expr => $<def>it:ident),*) => { $(f($<use>it))* }; (\$it:tt) => { \$it }; }")
        check("a.rt" to "macro_rules! m { (\$it:ident) => { \$it }; ($<def>it:tt) => { $<use>it }; }")
    }

    // Clauses and AnTT

    /** Every clause has the names of `RattleGenerated.Prelude`. */
    fun testPreludeOfClauses() {
        val logic = arrayOf("logic/antt-project.json" to """{"name": "RattleGenerated"}""", "std/antt-project.json" to """{"name": "std"}""",
            "logic/src/Prelude.antt" to "pub from std.List use length, ◌≡◌\npub from std.List use some as Some")
        check(*logic, "std/src/List.antt" to "pub <def>length : A\npub ◌≡◌ : A", "a.rt" to "fn f() -> u8\n    ensures { <use>length result ≡ 1 }\n{}")
        check(*logic, "std/src/List.antt" to "pub length : A\npub <def>◌≡◌ : A", "a.rt" to "fn f() -> u8\n    ensures { length result <use>≡ 1 }\n{}")
        check(*logic, "std/src/List.antt" to "pub <def>some : A", "a.rt" to "fn f() -> u8\n    ensures { <use>Some result }\n{}")
        // A parameter is nearer
        check(*logic, "std/src/List.antt" to "pub length : A", "a.rt" to "fn f(<def>length: u8) -> u8\n    ensures { <use>length }\n{}")
    }

    fun testMarkedReexports() {
        check("b.antt" to "pub <def>map : A", "a.antt" to "unfoldable pub from b use map", "c.antt" to "from a use <use>map")
        check("b.antt" to "pub <def>◌++◌ : A", "a.antt" to "unfoldable pub from b use\n    length, ◌++◌", "c.antt" to "from a use ◌++◌\nf : A\nf = x <use>++ y")
    }

    fun testMutualDeclarations() {
        check("b.antt" to "mutual\n  pub data <def>Tree : Type 0 where\n    leaf : Tree\n\n  pub data Trees : Type 0 where\n    none : Trees\n", "a.antt" to "from b use <use>Tree")
        check("b.antt" to "mutual\n  pub data Tree : Type 0 where\n    leaf : Tree\n\n  pub data Trees : Type 0 where\n    <def>none : Trees\n", "a.antt" to "from b use none\nf : A\nf = <use>none")
    }

    /** What the checker itself has: the build has it in a folder with no project file. */
    fun testNativeModules() {
        check("antt-native/modules/Nat.antt" to "pub <def>ℕ : Type 0", "a.antt" to "from Prim.Native.Nat use <use>ℕ")
        check("antt-native/modules/Nat.antt" to "<def>pub ℕ : Type 0", "a.antt" to "from Prim.Native.<use>Nat use ℕ")
        check("antt-native/modules/Nat/Order.antt" to "pub <def>◌≤◌ : A", "a.antt" to "from Prim.Native.Nat.Order use ◌≤◌\nf : A\nf = a <use>≤ b")
    }

    fun testCrateInAnImport() {
        check(crate("low"), "low/src/lib.rt" to "<def>pub fn f() {}", "a.antt" to "from Rattle.<use>low.specs use one")
        check(crate("low"), "low/src/lib.rt" to "<def>pub fn f() {}", "a.antt" to "from Rattle.low.<use>crate.needs use one")
    }

    // Modules that a library passes on

    private val list = arrayOf("lib/antt-project.json" to """{"name": "lib"}""", "lib/src/Defs.antt" to "pub mod Perm")

    /** As in AnTT's `std.List`, where `Perm` is a type and also the module with its lemmas. */
    fun testATypeWithAModulesName() {
        check(*list, "lib/src/Defs/Perm.antt" to "pub trans : A", "lib/src/Core.antt" to "pub <def>Perm : A",
            "lib/src/List.antt" to "pub use lib.Defs.Perm\npub from lib.Core use Perm", "a.antt" to "from lib.List use Perm\nf : <use>Perm")
        check(*list, "lib/src/Defs/Perm.antt" to "pub trans : A", "lib/src/Core.antt" to "pub <def>Perm : A",
            "lib/src/List.antt" to "pub from lib.Core use Perm\npub use lib.Defs.Perm", "a.antt" to "from lib.List use Perm\nf : <use>Perm")
    }

    fun testAModuleThatAnotherPassesOn() {
        // A field of that name elsewhere must not be taken for it
        val other = "lib/src/Other.antt" to "pub record R : Type 0 where\n  pub trans : A"
        check(*list, other, "lib/src/Defs/Perm.antt" to "pub <def>trans : A", "lib/src/List.antt" to "pub use lib.Defs.Perm", "a.antt" to "use lib.List.Perm\nf : A\nf = Perm.<use>trans")
        check(*list, other, "lib/src/Defs/Perm.antt" to "pub <def>trans : A", "lib/src/List.antt" to "pub use lib.Defs.Perm as P", "a.antt" to "use lib.List.P\nf : A\nf = P.<use>trans")
        check(*list, other, "lib/src/Defs/Perm.antt" to "pub <def>trans : A", "lib/src/List.antt" to "pub use lib.Defs.Perm", "a.antt" to "from lib.List.Perm use <use>trans")
        check(*list, "lib/src/Defs/Perm.antt" to "<def>pub trans : A", "lib/src/List.antt" to "pub use lib.Defs.Perm", "a.antt" to "use lib.List.<use>Perm")
        // Only what is public is passed on
        check(*list, "lib/src/Defs/Perm.antt" to "pub trans : A", "lib/src/List.antt" to "use lib.Defs.Perm", "a.antt" to "from lib.List.Perm use <use>trans")
    }

    /** Neither finds a module, and neither may ask forever. */
    fun testModulesThatPassOnEachOther() {
        check("lib/antt-project.json" to """{"name": "lib"}""", "lib/src/A.antt" to "pub use lib.B.P", "lib/src/B.antt" to "pub use lib.A.P", "a.antt" to "from lib.A.P use <use>one")
        check("lib/antt-project.json" to """{"name": "lib"}""", "lib/src/A.antt" to "pub use lib.A.P", "a.antt" to "from lib.A.P use <use>one")
        check("lib/antt-project.json" to """{"name": "lib"}""", "lib/src/A.antt" to "pub use lib.A.P.P", "a.antt" to "from lib.A.P use <use>one")
    }
}
