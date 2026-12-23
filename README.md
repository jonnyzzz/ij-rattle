# Rattle and AnTT

**Website: [ratchet-ide.dev](https://ratchet-ide.dev)** · **Plugin: [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/37607-rattle-and-antt)**

<a href="https://buy.stripe.com/7sYbJ21sDddO25n1AZaZi0b"><img align="right" src="docs/screenshots/coffee.svg" alt="Treat me to a coffee" height="20"></a>[![Build](https://github.com/jonnyzzz/ij-rattle/actions/workflows/build.yml/badge.svg)](https://github.com/jonnyzzz/ij-rattle/actions/workflows/build.yml)

**Rattle and AnTT** is a plugin for **IntelliJ IDEA**, **Android Studio** and other IntelliJ-based IDEs. It supports
[Rattle](https://github.com/anthropics/rattle), a Rust-like, dependently-typed language, and AnTT, the language of its
contracts and proofs.

It is an unofficial community plugin by Eugene Petrenko, [jonnyzzz.com](https://jonnyzzz.com), and isn't affiliated with
or endorsed by Anthropic or JetBrains.
[Sponsor it on GitHub](https://github.com/sponsors/jonnyzzz), see [other ways to support it](https://jonnyzzz.com/support),
or [work with me](https://jonnyzzz.com/services).

**Watch the plugin in 55 seconds:**

[![Watch the video on YouTube: Rattle and AnTT plugin for IntelliJ IDEA and Android Studio](docs/screenshots/video.png)](https://youtu.be/Q4tq-J0325A)

## Install

Install [**Rattle and AnTT** from JetBrains Marketplace](https://plugins.jetbrains.com/plugin/37607-rattle-and-antt): in the IDE, open
**Settings | Plugins | Marketplace**, and search for `Rattle and AnTT`. The plugin needs an IDE of version 2026.2 or later.

Or download `ij-rattle-<version>.zip` from a [release on GitHub](https://github.com/jonnyzzz/ij-rattle/releases), and choose it
in **Settings | Plugins | ⚙ | Install Plugin from Disk...**. [RELEASE_NOTES.md](RELEASE_NOTES.md) says what is new.

**Experimental: [Ratchet IDE](https://github.com/jonnyzzz/ratchet-ide)** is an IDE of its own with this plugin and without AI features, built on the open-source
[IntelliJ Community](https://github.com/JetBrains/intellij-community). There is [a preview](https://github.com/jonnyzzz/ratchet-ide/releases/tag/ide-v263.9005.84.200) to try, as is and not signed.
For daily work, take the plugin.

## Features

- Syntax highlighting for `.rt` and `.antt` files, with color settings for each
- Colors for variables, mutable variables, parameters, fields, calls and type parameters, and for tactics in AnTT
- AnTT inside Rattle: the braces of `requires`, `ensures`, `ghost`, `prove!` and the other clauses are read as AnTT
- Go to Declaration, Find Usages and Rename, also from a contract to the definitions in `specs/`
- Renaming a module, in Rattle or AnTT, also renames its file and the folder of its submodules, and the other way round
- Safe Delete, which removes a declaration with its comments, or in AnTT with its equations, and shows its usages first if there are any
- Introduce Variable in Rattle, for an expression that can be computed right before its statement
- Icons in the gutter that run a program or a test, or check a contract or a proof, with `bazel` or `antt` from your `PATH`
- Reformat Code with Rattle's `rattle_format` and AnTT's `antt fmt`, if they are in your `PATH`
- Usage counts above functions, types and definitions, such as `3 usages`. A click lists them
- Gutter icons that lead from a function to its proofs in `proofs/`, and back
- Go to Class and Go to Symbol, the structure view and breadcrumbs
- Quick documentation, with a function's contract or a definition's type
- Completion of names, keywords and attributes, after `.` and `::` with what the type or the module has, and of AnTT's symbols: type `\to` for `→` or `\==` for `≡`
- Indents for new lines, errors for unpaired brackets, bracket matching, folding, and line and block comments

The plugin finds names by scopes, imports and simple types, and doesn't infer types as the compiler does. So a method call
may offer several targets or none, and names that only a build generates may lead nowhere. A declaration has no usage count if its name
is in too many files, or if the plugin finds no use of it. In a `.rt` file, the comment
actions always use Rattle's `//`, even in a clause. The plugin leaves `.rs` files to the IDE's Rust support. It reads the
AnTT kernel's own `.core.antt` files as ordinary AnTT, so it may report brackets there that are fine.

### Rattle's own tools

The icons in the gutter and Reformat Code run `bazel`, `antt` and `rattle_format` from your `PATH`. In Rattle's own repository,
Reformat Code can also build `rattle_format` with Bazel.

There are no official binaries of `antt` and `rattle_format`. From version 1.144, **Settings | Languages & Frameworks | Rattle and AnTT** can download
those of the [Rattle Foundation](https://github.com/rattle-foundation/rattle), a project of volunteers that isn't Anthropic's:

| | Linux x86-64 | Windows x86-64 | macOS on Apple silicon |
|---|---|---|---|
| AnTT: check and format `.antt` | Yes | Yes | Yes |
| Rattle: format `.rt` | Yes, 3.5 GB on the disk | Yes | Not yet |

They are an early preview that nobody has audited, so use them only on code that you trust. Nothing is downloaded until you click and confirm,
the plugin checks each file's checksum, and what is in your `PATH` comes first.

AnTT's language server can be connected with any LSP client for the IDE. Build `antt` as
[its README](https://github.com/anthropics/rattle/blob/main/antt/README.md) says, and have the client start `antt lsp`
for `*.antt` files. It adds what needs the real checker: errors, goals, types and formatting.

### Usage statistics, only if you allow them

The plugin asks once whether it may send usage statistics. Only after a yes, and only while you use `.rt` or `.antt` files, it sends one event
at most every 12 hours to PostHog in the USA: a random ID, the versions of the plugin and the IDE, and the kind of system. It never sends
code, file names or your name. The [privacy policy](https://ratchet-ide.dev/privacy.html) lists everything.

Change your answer in **Settings | Languages & Frameworks | Rattle and AnTT**, or set the environment variable `RATCHET_IDE_ANALYTICS=0` or
`DO_NOT_TRACK=1` to rule it out.

## Screenshots

The code is from [Rattle's `exprc` example](https://github.com/anthropics/rattle/tree/main/rattle/examples/exprc).

**Code, project and structure:**

![A Rattle function with its contract, next to the project and the structure view](docs/screenshots/overview.png)

**A function and its proof.** The gutter icons lead from one to the other:

![A Rattle function on the left, and its proof in AnTT on the right](docs/screenshots/proof.png)

**Quick documentation**, with the whole contract:

![A popup with the signature, the contract and the comment of a function](docs/screenshots/documentation.png)

**AnTT's symbols**, by their names:

![A list of symbols such as × and α, with names such as \\times and \\alpha](docs/screenshots/symbols.png)

**Find Usages** in code, specs and proofs:

![A list of the 19 usages of a definition, in .antt and .rt files](docs/screenshots/usages.png)

**Run icons** next to functions with a contract, beside those that lead to the proofs:

![Two functions in Rattle with a green run icon in the gutter](docs/screenshots/run.png)

**Completion** behind a `.` or a `::`, with what the type has:

![A list of the variants of the enum Instr, behind Instr::](docs/screenshots/completion.png)

**Usage counts** above declarations:

![Two enums in Rattle, with 16 usages and 28 usages written above them](docs/screenshots/usage-counts.png)

<sub>Screenshots of JetBrains IDEs: Copyright © 2026 JetBrains s.r.o., used with permission. IntelliJ IDEA and the IntelliJ IDEA logo
are trademarks of [JetBrains s.r.o.](https://www.jetbrains.com)</sub>

## Compatibility

The plugin depends only on the IntelliJ Platform, and needs version 2026.2 (build 262) or later.

| IDE | Status |
|---|---|
| IntelliJ IDEA 2026.2 and 2026.3 | Checked by the Plugin Verifier on each build |
| Android Studio Rabbit 3 (2026.2.3) | Checked by the Plugin Verifier on each build |
| JetBrains Focus | Not released yet, so not checked |

## With the Bazel plugin

JetBrains' Bazel plugin leaves files that it doesn't know out of the IDE's index. Then there are no usages, proofs or colors
of names in Rattle and AnTT. Add this to the project's `.bazelproject`, and sync again:

```
index:
  *.rt
  *.antt
```

Ratchet IDE does this by itself.

## Building

```shell
./gradlew buildPlugin    # makes build/distributions/ij-rattle-<version>.zip
./gradlew check          # runs the tests
./gradlew runIde         # starts an IDE with the plugin
./gradlew verifyPlugin   # checks the plugin against the IDEs above
```

The lexers, the parsers and the index can be tested on all of Rattle's own sources, given a checkout of them:

```shell
./gradlew test -PrattleSources=../rattle
```

The build uses JDK 21, which Gradle downloads if it finds none, but Gradle needs Java 17 or later to start.

The ZIP can be [installed](#install) like a downloaded one.

All that the build downloads has a fixed version and a checksum: the dependencies and the IDEs in
[verification-metadata.xml](gradle/verification-metadata.xml), Gradle in
[gradle-wrapper.properties](gradle/wrapper/gradle-wrapper.properties), and the actions in the workflows by their commits.
After changing a version, add the new checksums, and review what changed. This needs an empty Gradle home, since Gradle
leaves out what it has read before:

```shell
GRADLE_USER_HOME=$(mktemp -d) ./gradlew --write-verification-metadata sha256 check buildPlugin verifyPlugin
```

This adds the JetBrains Runtime and Android Studio only for the current operating system. Take those for others from the
`.checksum` file next to the runtime's download, and from the
[list of Android Studio releases](https://jb.gg/android-studio-releases-list.json).

## Releasing

GitHub Actions has four workflows:

- **Build** runs on each push and pull request. It compiles the plugin, runs the tests, and verifies it against the IDEs above.
- **Rattle sources** runs on each push and pull request too. It reads all of Rattle's own `.rt` and `.antt` files with the
  plugin's lexers, parsers and index, and resolves the names in Rattle's tests, at the commit that [the workflow](.github/workflows/rattle.yml) names. Run it by hand
  to try another commit or branch, such as `main`.
- **Release** is run by hand on `main`. It does the same as Build, and makes a GitHub pre-release with
  `ij-rattle-<version>.zip`, `EULA.md`, `LICENSE.md` and `NOTICE.md`. The ZIP has these three too. The version is
  `1.<build counter>`: 1.141 for the first release, and then one more than the last release's. Its notes are `RELEASE_NOTES.md`, which has to start
  with that version. The short ones for Marketplace are in `change-notes` in `plugin.xml`. A run that fails uses up no
  version. To rehearse a release, push to the branch `release-check`: that makes a draft, checks it, and deletes it.
  Releases are meant to be [immutable](https://docs.github.com/en/code-security/concepts/supply-chain-security/immutable-releases),
  with **Settings | General | Releases | Enable release immutability**: their files and tags can't change once published.
- **Publish to JetBrains Marketplace** is run by hand with the version of a GitHub release. It uploads that release's ZIP as
  it is, and then marks the release as the latest.

Publishing needs a permanent token from [My Tokens](https://plugins.jetbrains.com/author/me/tokens) in the repository
secret `JETBRAINS_MARKETPLACE_TOKEN`. JetBrains Marketplace takes a plugin's first version only by hand, at
[Upload plugin](https://plugins.jetbrains.com/plugin/add).

## Contributing

[docs/development.md](docs/development.md) says how the plugin works inside, and what to mind when changing it.
See [CONTRIBUTING.md](CONTRIBUTING.md), also for how to report a problem. A pull request accepts the Contributor License
Agreement in it.

## Thanks

- [Dima Loktev (@ptmt)](https://github.com/ptmt), whose plugin [ptmt/rattle-intellij-plugin](https://github.com/ptmt/rattle-intellij-plugin) gave the ideas for the usage counts, Safe Delete, Introduce Variable and completion by type,
  and the code that renames a module with its file, that runs checks from the gutter, and that formats files. [NOTICE.md](NOTICE.md) has its license.

## Support and services

- **Support the plugin:** sponsor my open-source work on [GitHub Sponsors](https://github.com/sponsors/jonnyzzz), or see
  [jonnyzzz.com/support](https://jonnyzzz.com/support) for other ways to help.
- **Work with me:** I help companies with AI agents, developer tools, and JetBrains IDE plugins and integrations, by
  subscription, as a consultant, or on a project. See [jonnyzzz.com/services](https://jonnyzzz.com/services).

## License

[Apache License 2.0](LICENSE.md). The plugin comes "as is", as the [EULA](EULA.md) says in detail. [NOTICE](NOTICE.md) credits [Rattle](https://github.com/anthropics/rattle), some of whose
examples are in [the tests](src/test/testData/rattle).
