#!/usr/bin/env python3
"""Collects the license texts and the notices of the third-party components, which have to come with the IDE.

    licenses.py <the folder with Bazel's downloaded JARs> <the folder for the texts>

- license-texts.txt has the full text of each license that a component may be under, from the SPDX project.
- component-notices.txt has the license and notice files from the JARs that the platform's build uses, once each. Those JARs are
  more than the IDE has, because it isn't known before the build which of them it takes.
"""
import hashlib
import pathlib
import re
import subprocess
import sys
import zipfile

SPDX = "https://raw.githubusercontent.com/spdx/license-list-data/v3.29.0/text/"
LICENSES = ("Apache-2.0", "MIT", "BSD-2-Clause", "BSD-3-Clause", "EPL-1.0", "EPL-2.0", "CDDL-1.1", "MPL-2.0", "LGPL-2.1-only", "GPL-2.0-only",
            "Classpath-exception-2.0", "CC-BY-2.5", "CC0-1.0", "OFL-1.1", "Unicode-3.0", "Zlib", "W3C", "Plexus", "NCSA", "CC-BY-SA-2.5", "OpenSSL", "ISC")
NOTICE = re.compile(r"^(META-INF/|META-INF/licenses?/|licenses?/)?[^/]*(licen[sc]e|notice|copying|copyright)[^/]*(\.txt|\.md|\.html)?$", re.I)

# These are in files that aren't JARs, or whose JARs have no notice
MORE = {
    "JNA": "java-native-access/jna/5.19.1/LICENSE",
    "libffi, in JNA": "java-native-access/jna/5.19.1/native/libffi/LICENSE",
    "Skiko": "JetBrains/skiko/v0.156.0/LICENSE",
    "Skia, in Skiko. The libraries inside Skia, such as HarfBuzz, ICU, FreeType and libpng, are also in Chromium: see chromium-credits.html": "JetBrains/skia/m156-24300fbbcb/LICENSE",
    "Ghostty's terminal library": "JetBrains/ghostty/108cacb17/LICENSE",
    "winpty, for Windows": "rprichard/winpty/1710de95bf46d612f8d1fd0f7c6a4b477e7f4c46/LICENSE",
    "Windows Terminal, for Windows: OpenConsole.exe and conpty.dll": "microsoft/terminal/v1.24.12741.0/LICENSE",
    "The libraries in Windows Terminal": "microsoft/terminal/v1.24.12741.0/NOTICE.md",
}
# The platform's build only uses these for plugins that the IDE doesn't have
NOT_IN_THE_IDE = ("hunspell-", "openhtmltopdf-", "languagetool", "language-", "model-license", "junit", "testng")

jars, output = map(pathlib.Path, sys.argv[1:])
line = "=" * 100

texts = []
for name in LICENSES:
    text = subprocess.run(["curl", "-fsSL", "--retry", "5", "--retry-all-errors", f"{SPDX}{name}.txt"], check=True, capture_output=True).stdout
    texts.append(f"{line}\n{name}\n{line}\n\n{text.decode().strip()}\n")
(output / "license-texts.txt").write_text("\n".join(texts))

notices = {}
for jar in sorted(jars.glob("*/file/*.jar")):
    if jar.name.endswith("-sources.jar") or jar.name.startswith(NOT_IN_THE_IDE): continue
    try:
        with zipfile.ZipFile(jar) as file:
            for name in file.namelist():
                if NOTICE.match(name) and not name.endswith((".class", "/")):
                    data = file.read(name)
                    if b"\0" in data: continue  # Not a text
                    text = data.decode("utf-8", "replace").replace("\r\n", "\n").strip()
                    if text: notices.setdefault(hashlib.sha256(text.encode()).digest(), (text, []))[1].append(jar.name)
    except zipfile.BadZipFile: pass
for name, address in MORE.items():
    text = subprocess.run(["curl", "-fsSL", "--retry", "5", "--retry-all-errors", f"https://raw.githubusercontent.com/{address}"], check=True, capture_output=True).stdout
    notices.setdefault(hashlib.sha256(text).digest(), (text.decode().strip(), []))[1].append(name)
if len(notices) < 50: sys.exit(f"Only {len(notices)} notices in the JARs in {jars}")
(output / "component-notices.txt").write_text(
    "The license and notice files of the libraries that the build of Ratchet IDE uses. Some of these libraries aren't in the IDE.\n\n"
    + "\n".join(f"{line}\n{', '.join(sorted(set(names)))}\n{line}\n\n{text}\n" for text, names in notices.values()))
print(f"{len(LICENSES)} license texts and {len(notices)} notices")
