# Developing the plugin

What the code and the [README](../README.md) don't say by themselves, for whoever changes the plugin next, people and
coding agents alike. The README has the features, the build commands and the release workflows. Correct this file in the
same commit as what it describes.

## How it works

Rattle (`.rt`) and AnTT (`.antt`) are two languages with one set of PSI classes, in `src/main/kotlin/com/jonnyzzz/rattle`:

| Where | What |
|---|---|
| `RattleLexer`, `RattleParser` | Rattle. The braces of a clause, such as `ensures { .. }`, hold tokens of `AnttTokens`, and `AnttParsing` parses them. |
| `antt/AnttLexer`, `antt/AnttParser` | AnTT, whose declarations follow from the layout of lines |
| `antt/AnttDeclarations` | Lists a file's AnTT declarations from its text alone, for the index |
| `psi/Psi.kt` | `NamedElement` for all that has a name, `Kind` for what it is, `ReferenceElement` for each mention |
| `psi/Index.kt` | `DeclarationIndex`: where each name is declared. `LibraryIndex`: crates from `BUILD.bazel`, AnTT libraries from `antt-project.json` |
| `psi/Modules.kt`, `psi/Types.kt`, `psi/RattleReference.kt` | What a name in Rattle means: modules and imports, simple types, then the rest |
| `psi/Members.kt` | All that a type or a module has, for completion. Where the type isn't known, completion offers the crate's members. It can't tell which types an `impl<T> A for T` is for, so the methods of the crate's traits come last |
| `psi/AnttReference.kt` | What a name in AnTT means, also in a clause |
| `psi/Crates.kt` | A crate's folder, and the names that Rattle's build generates: `expr-impl-UnOp-eval` is `eval` of `impl UnOp` in `src/expr.rt`. The links between code and proofs rest on these. |
| `run/` | The commands behind the icons in the gutter. `Commands` picks them, by the text of `BUILD.bazel` |
| `tools/` | `Tools` finds `antt` and `rattle_format`, in the `PATH` or among its downloads, and installs these. `ToolsSettings` is its part of the settings page |
| `features/`, `Editing.kt`, `Indents.kt` | The IDE's features, registered in `plugin.xml` |

## What must stay true

- **The parsers leave types, expressions and terms as flat runs** of names and brackets. So don't expect a tree of an
  expression in the PSI: `Types` reads backwards from a `.` instead, and `Expressions` decides from the operators whether some
  neighbours are a whole expression. It refuses what it isn't sure of.
- **Resolving a name must not parse unrelated files.** Rattle has some 500 MB of proofs. Ask `DeclarationIndex` first,
  choose among its `Place`s, and only then call `element()`. `FeaturesTest.testOnlyTheTargetIsParsed` checks it.
- **`AnttDeclarations` must find all that `AnttParser` declares**, at the same offsets. Change both together.
  `SourcesParserTest` compares them.
- **Raise `getVersion()` of an index when what it stores changes.** For `DeclarationIndex` that includes `RattleParser`,
  `AnttDeclarations`, `Crate.pathInFile`, and the order of `Kind`, which is stored by its ordinal.
- **Lookahead and recursion have limits** (`MAX_AHEAD`, `MAX_DEPTH`), and long scans call `ProgressManager.checkCanceled()`.
  Without them, broken code hangs the editor.
- **`UsageCounts` runs for each declaration of an open file**, so it leaves out names that are in too many files, and operators, which would mean reading
  every file. AnTT's names may be in more files than Rattle's, since following them needs no types. It says nothing instead of "no usages", because some uses can't be followed.
- **Code from others is named in `NOTICE.md`**, with its license, and at the top of the file that has it. The plugin's ZIP includes `NOTICE.md`.
- **References are soft**, and a name that is too ambiguous leads nowhere (`MAX_CHOICES`) rather than to a guess.
- **Rattle's `library/std` has links to files in `library/third_party`.** Each of these files must count once.
- **Only `com.intellij.modules.platform` is a dependency**, so that the plugin loads in every IDE. Use no internal API.
- **`usage/Usage.kt` sends nothing without an explicit yes, and nothing while no Rattle or AnTT file is in use.** JetBrains Marketplace's
  approval guidelines, 2.2(d) and (e), demand both. `UsageTest` has the names of all values that it sends: the privacy policy lists the same, so
  change the policy first. PostHog's project token is in the source on purpose: it can only send events.
- **The plugin's name and ID are both in `build.gradle.kts` and in `plugin.xml`**, and the build's win. The ID
  `com.jonnyzzz.rattle` can't change any more, since it has been uploaded to Marketplace. The name must not have
  "IntelliJ", "IDEA", "JetBrains" or "Plugin" in it (`PluginNameTest`).

## Tests

Write the test first, and see it fail. Where to add one:

| For | Test |
|---|---|
| Following a name through modules, crates and types | `ResolveTest`: a small project, where `<use>` has to lead to `<def>` and nothing else |
| Rare but valid code | `EdgeCasesTest`, with the same markers. Without a `<def>`, the name has to lead nowhere |
| Unfinished or damaged code, and hangs | `BrokenInputTest` |
| Typing, pasting, undo, and edits while indexing | `EditingTest` |
| Renaming a module with its file | `RenameModuleTest`, `RenameAnttModuleTest`, and `RenameModuleUndoTest` on a real disk, which undo needs |
| Completion after `.` and `::` | `TypedCompletionTest`, and `SourcesResolveTest` for how often it is right in Rattle's sources |
| The theorems of the [gift cards](#ratchet-ide-and-the-website) | `GiftsTest`, only with `-PgiftProofs` |
| Reformat Code | `FormatTest`, with scripts in place of the formatters |
| Running something from the gutter | `RunTest` |
| Downloading the tools | `ToolsTest`, with a server of its own. `-PrattlePackages=<folder>` also unpacks real archives there, next to their `releases.json` |
| Deleting a declaration | `SafeDeleteTest` |
| Introducing a variable | `IntroduceVariableTest` |
| What the editor shows above a declaration | `UsageCountsTest` |
| Time that grows faster than the file | `PerformanceTest`, which compares two sizes and not seconds |
| Rattle's own examples | `ExamplesTest`, on the unmodified copies in `src/test/testData/rattle` |

After a change to a lexer, a parser, an index or resolving, also run what the **Rattle sources** workflow runs. It needs a
checkout of [Rattle](https://github.com/anthropics/rattle):

```shell
./gradlew test --tests '*Sources*' -PrattleSources=../rattle
```

At Rattle's commit `3237c14`, this gives:

- 38,097 files parsed, 6 of them with problems. Those that the test accepts are in Rattle's `tests/errors`, or are
  `.core.antt` files.
- 1,883 files in Rattle's `tests`, 2 of them with syntax errors, both on purpose.
- 95.2% of the names in the `.rt` files there lead to a declaration, and 87.4% in `.antt`, leaving out built-in words and
  `tests/errors`. The test fails below 94% and 86%. Raise these limits when resolving gets better, and don't lower them to
  make a change pass.

The rest are mostly names that macros or Rattle's build generate, and methods that need real type inference.

## Changing versions

- **An IDE to verify against** is in three places that must agree: `verifiedIdes` in `build.gradle.kts`, the matrix in
  `build.yml`, and the README's table.
- **Rattle's commit** is `RATTLE_COMMIT` in `rattle.yml`. The examples in `src/test/testData/rattle` are from the same one,
  and their README names it.
- **The Plugin Verifier** has a fixed version in `build.gradle.kts`. Without one, each build asks every repository for the newest, even with
  a full cache, and fails if one refuses. Raise it at times, with its checksum: newer versions know newer IDEs.
- **Checksums:** the README says how to add them. `--write-verification-metadata` on one system misses the JetBrains Runtime
  and Android Studio of the others, and the build then fails there, such as in CI on Linux.
- Use no snapshot versions, and pin actions by commit.

## Releasing

- **After a change to a workflow or the build, rehearse:** `git push origin main:release-check`, and delete the branch
  after the run.
- **Don't push workflow changes to `main` while a release or a rehearsal runs.** GitHub then refuses to create the release.
  A new run uses the same version.
- **`RELEASE_NOTES.md` has to start with the next version**, or the release stops at once. Update `change-notes` in `plugin.xml` with it.
- **A published release can't be corrected**, since releases are immutable. A fix needs the next version.
- A push to `main` cancels the checks of the commit before it.

## Ratchet IDE and the website

Both are in [ratchet-ide](https://github.com/jonnyzzz/ratchet-ide) since 2026-12-24, with their history up to then: the IDE, its license service, https://ratchet-ide.dev and its gift cards.
The history here still has them too. What ties this repository to that one:

- **The IDE takes the newest release of the plugin from here**, so the plugin comes out first.
- **The website repeats what the README says** about features, limits, installing and supported IDEs, and has copies of the screenshots and the icons. Change both together.
- **The plugin links to the [privacy policy](https://ratchet-ide.dev/privacy.html).** If the plugin sends anything new, change the policy there first.
- **The gift cards show their proofs in the plugin's colors.** `GiftsTest` compares them, with the theorems from there: the workflow **Rattle sources** gets them. If a color changes, write the new ones into a checkout next to
  this one, and push both: `./gradlew test --tests '*GiftsTest*' -PgiftProofs=../ratchet-ide/website/proofs -PupdateGifts`
- **The prices are for Ratchet IDE, and never for the plugin.** JetBrains Marketplace's Developer Agreement, 4.4, forbids any fees for a
  free plugin. Keep prices, and links to them, out of the plugin, its description, its Marketplace page and the README.
  The README's top has one button, "Treat me to a coffee", like the one on jonnyzzz.com/support, for the author's work: the author asked for it (2026-12-23). It buys nothing, and stays out of the other places.
- **The plugin stays "Rattle and AnTT"**, and both the plugin and the IDE say that they are unofficial.

## Decisions

- **No LSP client, and no build of Rattle's tools.** Language features go into the plugin's own PSI. (2026-12-21)
- **The plugin can download the Rattle Foundation's tools**, although they aren't official and there is no compiler for the Mac: see [#26](https://github.com/jonnyzzz/ij-rattle/issues/26).
  Only after a click and a yes that names the source and the size, never by itself, and only from the foundation's releases on GitHub. Its `releases.json` has the
  checksums, so they protect from damage, and not from a list that someone else has written. A package replaces the one before as a whole, or not at all. (2026-12-23)
- **The IDE bundles the platform's LSP client and its settings**, so that users can connect `antt lsp` themselves. The plugin
  still has no LSP code. (2026-12-22)
- **The plugin runs `bazel`, `antt` and `rattle_format` from the `PATH`, then its own downloads of the last two, and only when asked to**: by an icon in the gutter or Reformat
  Code. `antt fmt` gets the file itself, since it finds the project's operators by the path. (2026-12-22)
- **Learning Rattle in the IDE** is [an epic](https://github.com/jonnyzzz/ij-rattle/issues/5). Copy nothing from the course
  until its author allows it.
- **`.rs` files stay with the IDE's Rust support.**

## Current state

As of 2026-12-24:

- **1.143** is the newest release, and is on JetBrains Marketplace as [plugin 37607](https://plugins.jetbrains.com/plugin/37607-rattle-and-antt).
  1.141 has an older name and plugin ID, and isn't immutable.
- **1.143 is the first version with analytics.** PostHog's setting "Discard client IP data" is on, and has to stay on, as the
  privacy policy says.
- **The first preview of Ratchet IDE, [1.143](https://github.com/jonnyzzz/ij-rattle/releases/tag/ide-v1.143), stays here:** its files name this address for the sources.
- **The Publish workflow works.** It ran for the first time for 1.143. JetBrains approves each update before people see it.
- **Untested:** the plugin next to [another one called Rattle](https://plugins.jetbrains.com/plugin/37583)
  (`ai.dev.tools.rattle.rattle`), which is for the same files.
- **The screenshots and the [video](https://youtu.be/Q4tq-J0325A)** show 1.142 and Rattle's `exprc` example. The script that
  made them isn't in the repository. `docs/screenshots/tool/make.py` makes new ones, such as `usage-counts.png`, in Ratchet IDE. The video doesn't show the counts yet. Marketplace wants at least 1200 × 760 pixels, and these are 2560 × 1600.
