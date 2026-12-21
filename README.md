# Rattle for IntelliJ

[![Build](https://github.com/jonnyzzz/ij-rattle/actions/workflows/build.yml/badge.svg)](https://github.com/jonnyzzz/ij-rattle/actions/workflows/build.yml)

`rattle-intellij` is a plugin for IntelliJ-based IDEs that supports [Rattle](https://github.com/anthropics/rattle), a
Rust-like, dependently-typed language, and AnTT, the language of its contracts and proofs.

It is an unofficial community plugin.

## Features

- Syntax highlighting for `.rt` and `.antt` files, with color settings for each
- Colors for variables, mutable variables, parameters, fields, calls and type parameters, and for tactics in AnTT
- AnTT inside Rattle: the braces of `requires`, `ensures`, `ghost`, `prove!` and the other clauses are read as AnTT
- Go to Declaration, Find Usages and Rename, also from a contract to the definitions in `specs/`
- Gutter icons that lead from a function to its proofs in `proofs/`, and back
- Go to Class and Go to Symbol, the structure view and breadcrumbs
- Quick documentation, with a function's contract or a definition's type
- Completion of names, keywords and attributes, and of AnTT's symbols: type `\to` for `→` or `\==` for `≡`
- Errors for unpaired brackets, bracket matching, folding, and line and block comments

The plugin finds names by scopes and imports, and doesn't infer types. So a method call may offer several targets, and
names that only a build generates may lead nowhere. In a `.rt` file, the comment actions always use Rattle's `//`, even
in a clause. The plugin leaves `.rs` files to the IDE's Rust support. It reads the AnTT kernel's own `.core.antt` files as
ordinary AnTT, so it may report brackets there that are fine.

### Rattle's own tools

The plugin doesn't run Rattle's tools yet. There are no official binaries of them, and once there are some for each
operating system, the plugin is to download one.

Until then, AnTT's language server can be connected with any LSP client for the IDE. Build `antt` as
[its README](https://github.com/anthropics/rattle/blob/main/antt/README.md) says, and have the client start `antt lsp`
for `*.antt` files. It adds what needs the real checker: errors, goals, types and formatting.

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

The build uses JDK 21, which Gradle downloads if it finds none, but Gradle needs Java 17 or later to start.

To install the ZIP, use **Settings | Plugins | ⚙ | Install Plugin from Disk...**.

The build uses a [snapshot](https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html#using-snapshot-release)
of the IntelliJ Platform Gradle Plugin. Run Gradle with `--refresh-dependencies` to update it.

## Releasing

GitHub Actions has three workflows:

- **Build** runs on each push and pull request. It compiles the plugin, runs the tests, and verifies it against the IDEs above.
- **Release** is run by hand on `main`. It does the same, and makes a GitHub pre-release with the plugin's ZIP. The version is
  `1.<build counter>`, from 1.141 on, and each run counts, also one that fails.
- **Publish to JetBrains Marketplace** is run by hand with the version of a GitHub release. It uploads that release's ZIP as
  it is, and then marks the release as the latest.

Publishing needs a permanent token from [My Tokens](https://plugins.jetbrains.com/author/me/tokens) in the repository
secret `JETBRAINS_MARKETPLACE_TOKEN`. JetBrains Marketplace takes a plugin's first version only by hand, at
[Upload plugin](https://plugins.jetbrains.com/plugin/add).

## License

[Apache License 2.0](LICENSE). [NOTICE](NOTICE) credits [Rattle](https://github.com/anthropics/rattle), some of whose
examples are in [the tests](src/test/testData/rattle).
