package com.jonnyzzz.rattle

import com.intellij.codeInsight.lookup.LookupElementPresentation
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/** Completion after a `.` and a `::` offers what the type or the module has. */
class TypedCompletionTest : BasePlatformTestCase() {
    private val shown = mutableMapOf<String, String>()

    override fun setUp() {
        super.setUp()
        myFixture.addFileToProject("std/BUILD.bazel", "rattle_library(name = \"std\")")
        myFixture.addFileToProject("std/src/lib.rt", "pub mod prelude;\npub mod vec;\npub mod boxed;")
        myFixture.addFileToProject("std/src/prelude.rt", "pub use crate::vec::Vec;\npub use crate::boxed::Box;")
        myFixture.addFileToProject("std/src/vec.rt", "pub struct Vec<T> { len: usize }\nimpl<T> Vec<T> { pub fn new() -> Vec<T> {} pub fn push(&mut self, value: T) {} fn grow(&mut self) {} pub(crate) fn raw(&self) {} }")
        myFixture.addFileToProject("std/src/boxed.rt", "pub struct Box<T> { }")
        myFixture.addFileToProject("app/BUILD.bazel", "rattle_library(name = \"app\")")
        myFixture.addFileToProject("app/src/shapes.rt", """
            pub struct Point { pub x: u8, pub y: u16 }
            impl Point {
                pub const ZERO: u8 = 0;
                pub fn origin() -> Point { }
                pub fn scaled(&self, by: u16, round: bool) -> Point
                    requires { by ≡ 1 }
                { }
            }
            pub trait Named { fn name(&self) -> &str; fn loud(&self) -> String { } fn make() -> Self; }
            impl Named for Point { fn name(&self) -> &str { } }
            pub enum Shape { Circle(u8), Square { side: u8 } }
            impl Shape { pub fn unit() -> Shape { } pub fn area(self) -> u8 { } }
            pub struct Pair(pub u8, pub Point);
            fn helper() {}
        """.trimIndent())
        myFixture.addFileToProject("app/src/other.rt", "pub struct Other { pub unrelated: u8 }\nimpl Other { pub fn stranger(&self) {} }")
    }

    private fun complete(code: String): Set<String> {
        val text = "mod shapes;\nmod other;\nuse shapes::{Point, Shape, Named, Pair};\n$code"
        val path = "app/src/lib.rt"
        val file = myFixture.tempDirFixture.getFile(path)?.also { myFixture.saveText(it, text.replace("<caret>", "")) }
            ?: myFixture.addFileToProject(path, text.replace("<caret>", "")).virtualFile
        myFixture.configureFromExistingVirtualFile(file)
        myFixture.editor.caretModel.moveToOffset(text.indexOf("<caret>"))
        // Only one is inserted at once
        val all = myFixture.completeBasic() ?: return setOf("inserted: " + myFixture.editor.document.text.substring(text.indexOf("<caret>")).takeWhile(Char::isLetterOrDigit))
        shown.clear()
        all.forEach { shown[it.lookupString] = LookupElementPresentation().also(it::renderElement).run { itemText + tailText.orEmpty() + ": " + typeText } }
        return all.map { it.lookupString }.toSet()
    }

    fun testFieldsAndMethods() {
        assertEquals(setOf("x", "y", "scaled", "name", "loud"), complete("fn f(p: Point) { p.<caret> }"))
        assertEquals("x: u8", shown["x"])
        assertEquals("scaled(by: u16, round: bool): Point", shown["scaled"])
        assertEquals("name(): &str", shown["name"])
    }

    fun testReceivers() {
        assertEquals(setOf("x", "y", "scaled", "name", "loud"), complete("fn f() { let p = Point::origin(); p.scaled(1, true).<caret> }"))
        assertEquals(setOf("x", "y", "scaled", "name", "loud"), complete("fn f(p: Box<Point>) { let a = p.<caret>; }"))
        assertEquals(setOf("area", "g"), complete("impl Shape { fn g(&self) { self.<caret> } }") - setOf("name", "loud"))
    }

    fun testPrefix() {
        assertEquals("inserted: led", complete("fn f(p: Point) { p.sca<caret> }").single())
    }

    fun testTuples() {
        assertEquals(setOf("0", "1"), complete("fn f(p: (u8, Point)) { p.<caret> }").filter { it[0].isDigit() }.toSet())
        assertTrue(complete("fn f(p: Pair) { p.<caret> }").containsAll(listOf("0", "1")))
        assertEquals("1: Point", shown["1"])
    }

    /** What only its own crate can use isn't offered. */
    fun testOtherCrates() {
        val names = complete("fn f(all: Vec<u8>) { all.<caret> }")
        assertContainsElements(names, "push")
        assertDoesntContain(names, "grow", "raw", "len", "new", "stranger", "area")
        assertEquals("push(value: T): Vec", shown["push"])
    }

    fun testTypes() {
        assertEquals(setOf("ZERO", "origin", "scaled", "name", "loud", "make"), complete("fn f() { Point::<caret> }"))
        assertEquals("origin(): Point", shown["origin"])
        assertEquals("ZERO: u8", shown["ZERO"])
        assertEquals(setOf("Circle", "Square", "unit", "area"), complete("fn f() { Shape::<caret> }"))
        assertEquals(setOf("Circle", "Square", "unit", "area", "g"), complete("impl Shape { fn g() { Self::<caret> } }"))
    }

    fun testBounds() {
        assertEquals(setOf("name", "loud"), complete("fn f<T: Named>(t: &T) { t.<caret> }"))
        assertEquals(setOf("name", "loud", "make"), complete("fn f<T>() where T: Named { T::<caret> }"))
    }

    fun testModules() {
        assertEquals(setOf("Point", "Named", "Shape", "Pair", "helper"), complete("fn f() { shapes::<caret> }"))
        assertEquals(setOf("Point", "Named", "Shape", "Pair", "helper"), complete("use shapes::{<caret>};"))
        assertContainsElements(complete("fn f() { crate::<caret> }"), "shapes", "other", "f")
        // With what it passes on, but not what only it uses
        assertEquals(setOf("Vec", "Box"), complete("fn f() { std::prelude::<caret> }"))
    }

    /** Two types share a name, and one has an `impl` in another file. */
    fun testSameName() {
        myFixture.addFileToProject("app/src/a.rt", "pub struct Same { pub one: u8 }")
        myFixture.addFileToProject("app/src/b.rt", "pub struct Same { pub two: u8 }\nimpl Same { pub fn second(&self) {} }")
        myFixture.addFileToProject("app/src/more.rt", "use crate::a::Same;\nimpl Same { pub fn first(&self) {} }")
        assertEquals(setOf("one", "first"), complete("mod a; mod b; mod more; fn f(s: a::Same) { s.<caret> }") - setOf("name", "loud"))
        assertEquals(setOf("two", "second"), complete("mod a; mod b; mod more; fn f(s: b::Same) { s.<caret> }") - setOf("name", "loud"))
    }

    /** The methods of the crate's traits come last, since a type may have them in a way that isn't seen. */
    fun testTraitsOfTheCrate() {
        complete("impl<T> Named for T {} fn f(s: Shape) { s.<caret> }")
        val names = myFixture.lookupElementStrings!!
        assertEquals("area", names.first())
        assertContainsElements(names, "name", "loud")
        assertDoesntContain(names, "make", "stranger")
    }

    fun testMacros() {
        myFixture.addFileToProject("app/src/macros.rt", "#[macro_export]\nmacro_rules! shout { () => {} }")
        assertContainsElements(complete("mod macros; fn f() { crate::<caret> }"), "shout", "shapes")
    }

    /** The type parameters have a `(` and a `->` of their own. */
    fun testGenericMethods() {
        myFixture.addFileToProject("app/src/generic.rt", "pub struct Holder<T> { }\nimpl<T> Holder<T> { pub fn map<U, F: FnOnce(T) -> U>(self, f: F) -> Holder<U> {} pub fn make<F: Fn(self) -> u8>(f: F) {} }")
        assertEquals(setOf("map"), complete("mod generic; fn f(h: generic::Holder<u8>) { h.<caret> }") - setOf("name", "loud"))
        assertEquals("map(f: F): Holder<U>", shown["map"])
    }

    /** `core` has these types, and `std` adds to them. */
    fun testLibraryTraits() {
        myFixture.addFileToProject("core/BUILD.bazel", "rattle_library(name = \"core\")")
        myFixture.addFileToProject("core/src/lib.rt", "pub mod option;")
        myFixture.addFileToProject("core/src/option.rt", "pub enum Option<T> { None, Some(T) }")
        myFixture.addFileToProject("std/src/more.rt", "use core::option::Option;\npub trait StrExt { fn repeat(self, count: usize) -> String; fn twice(self) -> String {} }\n" +
            "impl StrExt for &str { fn repeat(self, count: usize) -> String {} }\npub trait Extra { fn extra(&self); }\nimpl<T> Extra for Option<T> { fn extra(&self) {} }\n" +
            "impl<'a, T> Extra for &'a [T] { fn extra(&self) {} }")
        assertEquals(setOf("repeat", "twice"), complete("fn f(s: &str) { s.<caret> }") - setOf("name", "loud"))
        assertEquals(setOf("extra"), complete("fn f(s: &[u8]) { s.<caret> }") - setOf("name", "loud"))
        assertEquals(setOf("extra"), complete("use core::option::Option; fn f(s: Option<u8>) { s.<caret> }") - setOf("name", "loud"))
    }

    fun testUnknownType() {
        assertContainsElements(complete("fn f() { missing().<caret> }"), "x", "stranger", "unrelated", "area")
    }
}
