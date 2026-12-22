package com.jonnyzzz.rattle

import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.TokenType
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/** Rare but valid code. In each case, the name behind `<use>` has to lead to the one behind `<def>`, or nowhere if there is none. */
class EdgeCasesTest : BasePlatformTestCase() {
    private fun check(extension: String, cases: List<String>) {
        val problems = cases.mapNotNull { case ->
            val def = case.replace("<use>", "").indexOf("<def>").takeIf { it >= 0 }
            val use = case.replace("<def>", "").indexOf("<use>")
            myFixture.configureByText("a.$extension", case.replace("<def>", "").replace("<use>", ""))
            val target = myFixture.file.findReferenceAt(use)?.resolve()?.textOffset
            val error = PsiTreeUtil.findChildOfType(myFixture.file, PsiErrorElement::class.java)?.errorDescription
            if (target == def && error == null) null else "leads to $target, not $def${error?.let { ", $it" }.orEmpty()}: $case"
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    fun testRattleBlocks() = check("rt", listOf(
        "fn f(<def>x: u8) { { let x = 1; } <use>x }",
        "fn f(x: u8) { { let <def>x = 1; <use>x } }",
        "fn f(x: u8) { let <def>x = x + 1; { <use>x } }",
        "fn f() { let (a, <def>b) = c; <use>b }",
        "fn f() { let [a, .., <def>b] = c; <use>b }",
        "fn f() { let Some(<def>x) = a else { return }; <use>x }",
        "fn f(<def>x: u8) { let Some(x) = a else { return <use>x }; }",
        "fn f() { let ref mut <def>x = a; <use>x }",
        "fn f() { let <def>x: Vec<[u8; 4]> = a; <use>x }",
        "fn f() { let <def>x; <use>x = 1; }",
        "fn f() { let <def>x = 1; /* } */ <use>x }",
        "fn f() { let <def>x = \"}\"; let y = '}'; <use>x }",
        "fn f() { let <def>x = r#\"\"}\"#; <use>x }",
        "fn f() { <use>g() } fn <def>g() {}",
        "fn f() { fn <def>g() {} <use>g() }",
        "fn f() { <use>g(); fn <def>g() {} }",
        "fn f() { const <def>N: u8 = 1; <use>N }",
    ))

    fun testRattleControl() = check("rt", listOf(
        "fn f() { 'a: for <def>x in y { break 'a <use>x; } }",
        "fn f() { for (i, <def>x) in y { for i in z { <use>x } } }",
        "fn f(<def>x: A) { for i in 0..<use>x {} }",
        "fn f(<def>x: A) { for x in y {} <use>x }",
        "fn f() { while let Some(<def>x) = a.pop() { <use>x } }",
        "fn f(<def>x: A) { while let Some(x) = a {} <use>x }",
        "fn f() { if let Some(a) = b { a } else if let Some(<def>c) = d { <use>c } else { e } }",
        "fn f(<def>c: A) { if let Some(a) = b { a } else if let Some(c) = d { c } else { <use>c } }",
        "fn f() { if let Some(<def>a) = b && let Some(c) = <use>a { c } }",
        "fn f() { let z = if let Some(<def>a) = b { <use>a } else { 0 }; }",
        "fn f(<def>a: A) { let z = if let Some(a) = b { a } else { 0 } + <use>a; }",
        "fn f(<def>a: A) { if a > (S { b: 1 }).b { <use>a } }",
        "fn f() { if let Some(<def>a) = if b { c } else { None } { <use>a } }",
        "fn f(<def>a: A) { if let Some(a) = if b { c } else { None } { a } else { <use>a } }",
        "fn f() { while let Some(<def>a) = unsafe { b() } { <use>a } }",
        "fn f() { if let Some(<def>a) = match b { B => { 1 } } { <use>a } }",
        "fn f() { for <def>a in if b { c } else { d } { <use>a } }",
        "fn f() { let <def>x = loop { break 1 }; <use>x }",
        "fn f() { let <def>x = if a { 1 } else { 2 }; <use>x }",
        "fn f() { loop { let <def>x = 1; if a { <use>x } } }",
        "fn f() { unsafe { let <def>x = 1; <use>x } }",
    ))

    fun testRattlePatterns() = check("rt", listOf(
        "fn f() { match a { A(<def>x) | B(x) => <use>x } }",
        "fn f() { match a { <def>x @ 1..=5 => <use>x } }",
        "fn f() { match a { P { <def>x, .. } => <use>x } }",
        "fn f() { match a { P { y: <def>x } => <use>x } }",
        "fn f() { match a { (A(<def>x), _) if <use>x > 1 => 1, _ => 2 } }",
        "fn f() { match a { (A(<def>x), _) if x > 1 => <use>x, _ => 2 } }",
        "fn f(<def>x: A) { match a { A(x) => x, _ => <use>x } }",
        "fn f(<def>x: A) { match <use>x { A(x) => x } }",
        "fn f() { match a { A(<def>x) => match b { B(y) => <use>x }, } }",
        "fn f() { match a { A(<def>x) => { <use>x }.g(), } }",
        "fn f() { match a { A => { 1 } B(<def>x) => { <use>x } } }",
        "fn f() { match a { &A(ref <def>x) => <use>x, } }",
    ))

    fun testRattleClosures() = check("rt", listOf(
        "fn f(x: A) { a.map(|<def>x| <use>x) }",
        "fn f(<def>x: A) { a.map(|x| x); <use>x }",
        "fn f() { a.map(|(<def>x, y): (u8, u8)| <use>x + y) }",
        "fn f(<def>x: A) { a.map(|y| y + <use>x) }",
        "fn f() { a.map(move |<def>x| { b.map(|y| <use>x) }) }",
        "fn f(<def>x: A) { a.map(|| <use>x) }",
        "fn f(<def>x: A) { let y = x | <use>x; }",
        "fn f(<def>x: A) { let y = a || <use>x; }",
        "fn f() { let g = |<def>x: &mut [u8]| <use>x; }",
    ))

    fun testRattleItems() = check("rt", listOf(
        "fn f<<def>T: A>(x: <use>T) {}",
        "fn f<'a, const <def>N: usize>(x: [u8; <use>N]) {}",
        "impl<<def>T> A for B<T> { fn f(x: <use>T) {} }",
        "struct S<<def>T> where T: A { x: <use>T }",
        "struct <def>S; fn f() -> <use>S { S }",
        "struct S { <def>x: u8 } fn f(s: S) { s.<use>x }",
        "struct S { <def>x: u8 } fn f(x: u8) { S { <use>x: x } }",
        "struct S { x: u8 } fn f(<def>x: u8) { S { x: <use>x } }",
        "struct S { x: u8 } fn f(<def>x: u8) { S { <use>x } }",
        "enum E { <def>A(u8), B } fn f() { E::<use>A(1) }",
        "struct S; impl S { fn <def>g(&self) {} fn h(&self) { self.<use>g() } }",
        "struct S; impl S { fn <def>g() {} fn h() { Self::<use>g() } }",
        "fn f(<def>x: u8) { print!(\"{}\", <use>x) }",
        "macro_rules! <def>m { () => {} } fn f() { <use>m!() }",
        "fn f(<def>x: u8) { a::<B<C>>(<use>x) }",
        "fn f(<def>x: u8) { a < b && c > <use>x }",
        "fn <def>r#type() {} fn f() { <use>r#type() }",
        "mod m { pub fn <def>g() {} } fn f() { m::<use>g() }",
        "trait <def>A {} impl <use>A for B {}",
        // An impl may be public and have a name
        "pub impl<<def>T> A for B<T> as C { fn f(x: <use>T) {} }",
        "struct S; pub impl A for S as C { fn <def>g() {} fn h() { Self::<use>g() } }",
        // A nested function doesn't see the variables around it
        "fn f(x: u8) { fn g() { <use>x } }",
        "fn f(x: u8) { fn g(<def>x: u8) { <use>x } }",
    ))

    fun testRattleClauses() = check("rt", listOf(
        "fn f(<def>x: u8)\n    requires { <use>x ≡ 1 }\n{}",
        "fn f(<def>x: u8)\n    requires a { λ y. y ≡ <use>x }\n    ensures b { ⊤ }\n{}",
        "fn f(x: u8)\n    ensures { λ <def>x. <use>x ≡ 1 }\n{}",
        "fn f() { let <def>x = 1; prove! { <use>x ≡ 1 } }",
        "fn f() { for <def>i in a { prove! { <use>i ≡ 1 } } }",
        "fn f(<def>x: u8)\n    ensures { {- } -} <use>x ≡ 1 }\n{}",
    ))

    fun testAntt() = check("antt", listOf(
        "f : A → A\nf = λ <def>x. <use>x\n",
        "f : A → A\nf x = λ <def>x. <use>x\n",
        "f : A → A\nf <def>x = (λ x. x) <use>x\n",
        "f : A\nf = let <def>x = a in <use>x\n",
        "f : A → A\nf <def>x = let x = <use>x in x\n",
        "f : (<def>x : A) → B <use>x\n",
        "f : {<def>x : A} → B <use>x\n",
        "f : (x : A) → B x\nf <def>y = <use>y\n",
        "f : A → A\nf (suc <def>n) = <use>n\nf zero = zero\n",
        "f : A → A\nf (suc n) = n\nf m = <use>n\n",
        "f : A → A\nf (<def>x , y) = <use>x\n",
        "f : A → A\nf <def>x' = <use>x'\n",
        "f : A → A\nf <def>x = {- x {- nested -} -} <use>x\n",
        "f : A → A\nf <def>x = -- x\n  <use>x\n",
        "<def>f : A\nf = a\ng : A\ng = <use>f\n",
        "g : A\ng = <use>f\n<def>f : A\nf = a\n",
        "data N : Type 0 where\n  zero : N\n  <def>suc : N → N\nf : N\nf = <use>suc zero\n",
        "data <def>N : Type 0 where\n  zero : <use>N\n",
        "record R : Type 0 where\n  <def>one : A\nf : R → A\nf r = r.<use>one\n",
        "mod M where\n  <def>f : A\n  f = a\n  g : A\n  g = <use>f\n",
        "mod _ (<def>w : W) where\n  f : A\n  f = <use>w\n",
        "<def>◌⊕◌ : A → A → A\nf : A\nf = a <use>⊕ b\n",
        "<def>if◌then◌ : A\nf : A\nf = <use>if a then b\n",
        "<def>«a b» : A\nf : A\nf = <use>«a b»\n",
        "f : A → A\nf <def>été = <use>été\n",
        "f : A → A\nf <def>x = record { one = <use>x }\n",
        "f : A → A\nf <def>one = record { one = <use>one }\n",
    ))

    /** Files without code, or with odd line ends and characters. */
    fun testOddFiles() {
        for (text in listOf("", " ", "\n", "\t", "\uFEFF", "// a", "/* a */", "-- a", "{- a -}", "😀", "a 😀 b", "\n\n\n", "   \n  ", "a".repeat(5000))) {
            for (extension in listOf("rt", "antt")) {
                myFixture.configureByText("a.$extension", text)
                myFixture.doHighlighting()
                myFixture.completeBasic()
                assertTrue(myFixture.file.textLength >= 0)
            }
        }
    }

    /** Rattle's compiler takes only ASCII letters in names, unlike AnTT and Rust. */
    fun testNamesOfOtherLetters() {
        val lexer = RattleLexer()
        lexer.start("été")
        assertEquals(TokenType.BAD_CHARACTER, lexer.tokenType)
        myFixture.configureByText("a.antt", "été : A\nété = a\n")
        assertEmpty(myFixture.doHighlighting(HighlightSeverity.ERROR))
    }

    fun testValidCodeHasNoErrors() {
        for ((extension, code) in listOf(
            "rt" to "fn f<'a>(x: &'a str) -> char { 'a' }",
            "rt" to "fn f() { a[b(c)[d]] = |x| { [x; 3] }; }",
            "rt" to "fn f() { let c = b'{'; let d = '\\''; let e = '\"'; let s = b\"}\"; }",
            "rt" to "fn f() { /* a /* { */ } */ }",
            "rt" to "#![a(b = \"}\")]\n#[cfg(all(a, not(b)))]\nfn f() {}",
            "rt" to "fn f() -> impl Fn(u8) -> u8 + 'static { move |x| x }",
            "rt" to "fn f() { x = a << 2 >> 1; y >>= 1; z = 1..=2; w = 1.0e-3_f32; }",
            "rt" to "impl<T: ?Sized> A for dyn B<Item = T> where for<'a> &'a T: C {}",
            "antt" to "f : {A : Type 0} ⦃i : C A⦄ → A\nf {A} ⦃i⦄ = {! a !}\n",
            "antt" to "f : A\nf = \"} {- \" ++ 'x'\n",
            "antt" to "{- {- a -} { -}\nf : A\n",
        )) {
            myFixture.configureByText("a.$extension", code)
            assertEmpty(code, myFixture.doHighlighting(HighlightSeverity.ERROR))
        }
    }
}
