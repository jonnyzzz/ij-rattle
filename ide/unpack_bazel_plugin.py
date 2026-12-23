#!/usr/bin/env python3
"""Unpacks the Bazel plugin, as its own build makes it, into the form that a bundled plugin has to have.

    unpack_bazel_plugin.py <plugin-bazel.zip> <the folder for plugins> <version>

- The JARs of modules with loading="embedded" move from lib/modules to lib, where the IDE looks for them in bundled plugins.
- Modules that aren't in the ZIP, such as those for CLion, are removed from plugin.xml: a bundled plugin has to have them all.
- Its description says that this isn't JetBrains' build.
- The files of the aspect, which Bazel runs in a sync, move to where their library looks for them. Built as a part of another
  project, it has them in a folder with its own name, and every sync fails.
- The version is that of the platform. The ZIP has 9999.9.9, which no update could replace.
"""
import pathlib
import re
import sys
import zipfile

archive, plugins, version = sys.argv[1:]
with zipfile.ZipFile(archive) as file: file.extractall(plugins)
lib = pathlib.Path(plugins, "bazel-plugin/lib")

main = lib / "bazel-plugin.jar"
with zipfile.ZipFile(main) as file: entries = [(info, file.read(info)) for info in file.infolist()]
descriptor = next(data for info, data in entries if info.filename == "META-INF/plugin.xml").decode()

descriptor, count = re.subn(r"<version>[^<]*</version>", f"<version>{version}</version>", descriptor)
assert count == 1, "The Bazel plugin's plugin.xml has changed"

descriptor, count = re.subn(r"(<description><!\[CDATA\[)", r"\1<p>Built from JetBrains' open source for Ratchet IDE by jonnyzzz.com, and changed to be "
                           "bundled. JetBrains hasn't built or checked this copy.</p>", descriptor)
assert count == 1, "The Bazel plugin's description has changed"

# JetBrains stays the author. This says who has changed and built this copy
descriptor, count = re.subn(r"<name>Bazel</name>", "<name>Bazel (built by jonnyzzz.com)</name>", descriptor)
assert count == 1, "The Bazel plugin's name has changed"

missing = []
for tag, name in re.findall(r'(<module name="([^"]+)"[^>]*/>)', descriptor):
    if (lib / "modules" / f"{name}.jar").exists():
        if 'loading="embedded"' in tag: (lib / "modules" / f"{name}.jar").rename(lib / f"{name}.jar")
    else:
        assert "loading=" not in tag, f"The Bazel plugin needs {name}, and doesn't have it"
        descriptor = descriptor.replace(tag, "")
        missing.append(name)

aspect = lib / "modules/intellij.libraries.bazel.aspect.sdk.jar"
with zipfile.ZipFile(aspect) as file: files = {re.sub(r"^external/intellij_aspect_sdk[^/]*/", "", name): file.read(name) for name in file.namelist() if not name.endswith("/")}
assert "archive_ide.zip" in files and "config/aspect_ide.textproto" in files, "The aspect of the Bazel plugin has changed, and no sync would work"
with zipfile.ZipFile(aspect, "w", zipfile.ZIP_DEFLATED) as file:
    for name, data in files.items(): file.writestr(zipfile.ZipInfo(name), data, zipfile.ZIP_DEFLATED)
    file.writestr(zipfile.ZipInfo("META-INF/CHANGES.txt"), "Changed for Ratchet IDE by jonnyzzz.com, 2026: the files are in other folders. Their content is JetBrains'.\n")

with zipfile.ZipFile(main, "w", zipfile.ZIP_DEFLATED) as file:
    for info, data in entries:
        file.writestr(info, descriptor.encode() if info.filename == "META-INF/plugin.xml" else data)
print(f"Bazel plugin {version}, without {', '.join(missing)}")
