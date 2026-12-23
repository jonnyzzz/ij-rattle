# 1.143

## New
- **Completion by type:** behind a `.` or a `::`, the list has what the type or the module has, with parameters and types ([#25](https://github.com/jonnyzzz/ij-rattle/issues/25))
- **Run icons in the gutter:** run a program or a test, or check a contract or a proof, with `bazel` or `antt` from your `PATH` ([#19](https://github.com/jonnyzzz/ij-rattle/issues/19))
- **Reformat Code** with Rattle's `rattle_format` and AnTT's `antt fmt`, if they are in your `PATH` ([#23](https://github.com/jonnyzzz/ij-rattle/issues/23))
- **Usage counts** above functions, types and definitions, in Rattle and AnTT ([#8](https://github.com/jonnyzzz/ij-rattle/issues/8), [#13](https://github.com/jonnyzzz/ij-rattle/issues/13))
- **Renaming a module** also renames its file and the folder of its submodules, and the other way round ([#11](https://github.com/jonnyzzz/ij-rattle/issues/11))
- **Safe Delete,** which shows the usages first ([#15](https://github.com/jonnyzzz/ij-rattle/issues/15))
- **Introduce Variable** in Rattle ([#17](https://github.com/jonnyzzz/ij-rattle/issues/17))
- **Usage statistics, only if you allow them:** the plugin asks once. The [privacy policy](https://ratchet-ide.dev/privacy.html) lists what it sends

## Fixed
- **Go to Declaration in AnTT** finds names that one module passes on from another, such as `Perm.cons` after `use std.List.Perm`. Where a type and a module share a name, it goes to the type

## Kudos to Dima Loktev
All seven features at the top were inspired by [ptmt/rattle-intellij-plugin](https://github.com/ptmt/rattle-intellij-plugin), the plugin of [Dima Loktev (@ptmt)](https://github.com/ptmt).
Renaming modules with their files, the run icons and formatting are adapted from Dima's code, under its MIT license: see `NOTICE.md`. Thank you, Dima!

## Good to know
- It needs an IDE of version 2026.2 or later.
- The commands of `bazel`, `antt` and `rattle_format` were tested only with stand-ins for these tools. Please [report](https://github.com/jonnyzzz/ij-rattle/issues) what doesn't work with the real ones.
- This is an unofficial plugin, not affiliated with or endorsed by Anthropic or JetBrains.
