#!/usr/bin/env python3
"""Takes the parts without a license out of the platform's sources: see LEGAL.md, decision 13.

    without_unlicensed.py <the folder of intellij-community>

The terminal has two data files that JetBrains publishes without a license or a source: a trained model that sorts completion
suggestions, and a database of shell commands. Without them the terminal completes files, and the commands that its own code knows.

JCEF for Windows has two proprietary libraries of Microsoft. Windows 10 and 11 have d3dcompiler_47.dll themselves, and Chromium
takes that one. dxil.dll is only for WebGPU.
"""
import pathlib
import re
import sys

platform = pathlib.Path(sys.argv[1])
terminal = platform / "plugins/terminal"
for module in ("intellij.libraries.completion.ranking.sh", "intellij.terminal.libraries.completionDbWithExtensions"):
    for file, line in (("resources/META-INF/plugin.xml", rf' *<module name="{re.escape(module)}"[^>]*/>\n'),
                       ("intellij.terminal.iml", rf' *<orderEntry type="module" module-name="{re.escape(module)}"[^>]*/>\n')):
        path = terminal / file
        text, count = re.subn(line, "", path.read_text())
        if module in text: sys.exit(f"{path} has changed: it still names {module}")
        path.write_text(text)

# The model's only user
path = terminal / "resources/META-INF/terminal.xml"
text = re.sub(r" *<[^<>]*ShMLRankingProvider[^<>]*/>\n", "", path.read_text())
if "ShMLRankingProvider" in text: sys.exit(f"{path} has changed: it still names ShMLRankingProvider")
path.write_text(text)

path = platform / "platform/build-scripts/src/org/jetbrains/intellij/build/CommunityRepositoryModules.kt"
copy = '      copyDir(sourceDir = jcefOutputDir, targetDir = targetDir.resolve("jcef"), overwrite = true)\n'
text = path.read_text()
if text.count(copy) != 1: sys.exit(f"{path} has changed: it copies JCEF in another way")
path.write_text(text.replace(copy, copy + """      for (name in listOf("d3dcompiler_47.dll", "dxil.dll")) {
        Files.deleteIfExists(targetDir.resolve("jcef").resolve(name))
      }
"""))
