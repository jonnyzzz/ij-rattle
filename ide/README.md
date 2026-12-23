# Ratchet IDE

A free, open-source IDE for Rattle and AnTT, by [jonnyzzz.com](https://jonnyzzz.com), built from the source of the [IntelliJ Platform](https://github.com/JetBrains/intellij-community).
Unofficial: not affiliated with JetBrains or Anthropic. **It is experimental:** there are [previews](https://github.com/jonnyzzz/ij-rattle/releases/tag/ide-v1.143), and no full release yet. It has no AI features.

It has our plugin, Bazel, Git, the terminal, an LSP client with its settings, an embedded browser (JCEF), and support for Markdown,
JSON, YAML, TOML, XML, properties, EditorConfig and shell scripts. `verify.py` has the exact list.

| System | Downloads |
|---|---|
| macOS arm64 | `.dmg` |
| Linux x64 and arm64 | `.tar.gz` |
| Windows x64 and arm64 | `.exe` installer, `.zip` |

## Build it

You need Git, Python 3 with `brotli`, a JDK 21, and about 60 GB of disk. Bazel comes with the platform.

```shell
python3 -m pip install brotli
ide/build.sh all -Dintellij.build.target.os=current -Dintellij.build.target.arch=current
```

The results are in `ide/.work/out/artifacts`. Then check them on the system that they are for:

```shell
python3 ide/verify.py "<the unpacked IDE>"    # what is in it, for LEGAL.md
python3 ide/smoke.py "<the unpacked IDE>"     # it starts, with all plugins, and opens a project without errors
```

On macOS, add `-Dintellij.build.skip.build.steps=mac_dmg` if the disk image hangs. The workflow makes it in a step of its own.

## How it works

1. `build.sh sources` gets the commits in `versions.properties`, applies the patches in `patches`, and copies
   `product/`, `images/generated/` and `legal/` into the platform's project as the folder `rattle`.
2. `build.sh plugins` builds our plugin, and the Bazel plugin from [its source](https://github.com/JetBrains/hirschgarten).
   `unpack_bazel_plugin.py` changes its layout to that of a bundled plugin.
3. `build.sh dist` runs the platform's own build with our product: `RatchetIdeProperties.kt` has the plugins and names, and
   `RatchetPlugin.xml` the core. `licenses.py` and `spdx.py` add the license texts and correct the SPDX files.

**The version** is that of the plugin, such as 1.143. **The build number** for plugins is the platform's, such as `263.9005.84`,
so that compatibility works as in JetBrains' IDEs. As in Android Studio, the full number has our version at the end:
`RCH-263.9005.84.1.143`.

**The pictures** in `images/generated` come from the SVG files there: `python3 ide/images/generate.py`, on macOS with Chrome.

## The workflows

- **Ratchet IDE** (`ide.yml`) takes the newest released plugin, builds the IDE for all systems on Linux, then checks and starts each build on its own system.
  Its artifacts are encrypted with the secret `IDE_BUILD_KEY`, because the builds may not be passed on yet. To start one yourself,
  build it locally.
- **IDE platform update** (`ide-update.yml`) looks for a new stable platform once a day, and proposes it in a branch with a full build.
  For the pull request, turn on **Settings | Actions | General | Allow GitHub Actions to create and approve pull requests**.
  Without it, the workflow opens an issue.

After an update, `verify.py`, `sources.py` or `spdx.py` may fail because something is new. That is their purpose: find out where it
comes from and what its license is, and only then add it.

## Release it

Read the open points in [LEGAL.md](LEGAL.md#open-points-for-a-person) first. **They block a release.** Then:

1. Run the workflow **Ratchet IDE** on `main` with **release** on. It puts the file of the newest plugin release, as it is, into the IDE for each system, starts each
   IDE, and makes a draft of a pre-release, `ide-v<version>`: the plugin, the downloads, their SPDX files, checksums, and the source archives that the
   GPL and the LGPL ask for. The version is that of the plugin, so release the plugin first. Only people who can write to the repository see a draft.
2. Try the downloads from the draft, and publish it. Published releases can't be changed.

**Signing:** the downloads aren't signed by a known developer. The Mac app has an ad hoc signature, without which macOS would call it damaged. macOS still says that it can't check the app, and Windows
SmartScreen warns. That needs an Apple Developer ID and a Windows certificate.
