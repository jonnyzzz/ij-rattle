# Rattle for IntelliJ

[![Build](https://github.com/jonnyzzz/ij-rattle/actions/workflows/build.yml/badge.svg)](https://github.com/jonnyzzz/ij-rattle/actions/workflows/build.yml)

`rattle-intellij` is a plugin for IntelliJ-based IDEs that supports [Rattle](https://github.com/anthropics/rattle), a
Rust-like, dependently-typed language, and AnTT, the language of its contracts and proofs.

It is an unofficial community plugin.

## Features

- Syntax highlighting for `.rt` and `.antt` files, with color settings for each
- AnTT inside Rattle: the braces of `requires`, `ensures`, `ghost`, `prove!` and the other clauses are read as AnTT
- Errors for unpaired brackets
- Bracket matching, closing brackets and quotes, folding, and line and block comments

In a `.rt` file, the comment actions always use Rattle's `//`, even in a clause. The plugin leaves `.rs` files to the
IDE's Rust support. It doesn't resolve names or run the compiler yet.

## Compatibility

The plugin depends only on the IntelliJ Platform, and needs version 2026.2 (build 262) or later.

| IDE | Status |
|---|---|
| IntelliJ IDEA 2026.2 and 2026.3 | Checked by the Plugin Verifier on each build |
| Android Studio Rabbit 3 (2026.2.3) | Checked by the Plugin Verifier on each build |
| JetBrains Focus | Not released yet, so not checked |

## Building

```shell
./gradlew buildPlugin    # makes build/distributions/rattle-intellij-*.zip
./gradlew check          # runs the tests
./gradlew runIde         # starts an IDE with the plugin
./gradlew verifyPlugin   # checks the plugin against the IDEs above
```

The lexers can be tested on all of Rattle's own sources, given a checkout of them:

```shell
./gradlew test -PrattleSources=../rattle
```

Gradle downloads the JDK that the build needs, but needs Java 17 or later to start.

To install the ZIP, use **Settings | Plugins | ⚙ | Install Plugin from Disk...**.

The build uses a [snapshot](https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html#using-snapshot-release)
of the IntelliJ Platform Gradle Plugin. Run Gradle with `--refresh-dependencies` to update it.

## License

[Apache License 2.0](LICENSE)
