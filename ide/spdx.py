#!/usr/bin/env python3
"""Corrects the SPDX files that the platform's build makes. It writes them for JetBrains' own products.

    spdx.py <the folder with the downloads> <the folder of intellij-community>

- It says that each library of JetBrains is under JetBrains' user agreement. Those in OPEN are under Apache 2.0. Another one is an
  error: find out its license first.
- It names old versions of OpenJDK, CEF and JCEF.
- It misses the Bazel plugin and its aspect, our plugin, Ghostty's library, and the documentation from MDN.
"""
import json
import os
import pathlib
import re
import sys

# Where the license is written: in the Maven metadata, or in the headers of the published sources
OPEN = {
    "com.jetbrains.fus.reporting:ap-validation-all": "Maven metadata",
    "com.jetbrains.fus.reporting:fus-api": "Maven metadata",
    "com.jetbrains.fus.reporting:fus-api-jvm": "Maven metadata",
    "com.jetbrains.infra:download-pgp-verifier": "https://github.com/JetBrains/download-pgp-verifier",
    "org.jetbrains.diogen:diogen-analysis": "Maven metadata",
    "org.jetbrains.intellij.deps.kotlinx:kotlinx-coroutines-debug": "Maven metadata",
    "org.jetbrains.intellij.deps:rwmutex-idea": "headers of its sources",
    "org.jetbrains.kotlinx:kotlinx-collections-immutable-jvm": "Maven metadata",
    "org.jetbrains.nativecerts:jvm-native-trusted-roots": "https://github.com/JetBrains/jvm-native-trusted-roots",
    "org.jetbrains.teamcity:serviceMessages": "https://github.com/JetBrains/TeamCity.ServiceMessages",
    "org.jetbrains.terminal:completion-spec": "headers of its sources",
}
# The platform's list has these without a license. The same licenses are in components.txt
UNNAMED = {
    "io.github.classgraph:classgraph": "MIT",
    "net.jcip:jcip-annotations": "CC-BY-2.5",
    "org.ini4j:ini4j": "Apache-2.0",
    # The Eclipse Distribution License 1.0 is this one
    "org.jetbrains.intellij.deps:org.eclipse.jgit": "BSD-3-Clause",
    "org.ow2.asm:asm": "BSD-3-Clause",
    "CEF and Chromium, in JCEF": "BSD-3-Clause AND LGPL-2.1-or-later AND LicenseRef-Chromium-Credits",
}
CHROMIUM = {"licenseId": "LicenseRef-Chromium-Credits", "name": "The licenses of the libraries in Chromium",
            "extractedText": "See license/chromium-credits.html in the IDE. It has the text for each library."}
# JARs with one library whose license isn't Apache 2.0. The platform's list gives every JAR the product's license
JARS = {
    "lib/trove.jar": "LGPL-2.1-only",
    "lib/jetbrains.intellij.deps.java.atk.wrapper.linux.jar": "LGPL-2.1-only",
    "lib/intellij.libraries.java.compatibility.jar": "GPL-2.0-only WITH Classpath-exception-2.0",
}
BUILDS = {"licenseId": "LicenseRef-Ratchet-IDE-Builds", "name": "Terms for the ready-made builds of Ratchet IDE",
          "extractedText": "https://ratchet-ide.dev/terms.html. Each component stays under its own license, which these terms don't limit."}
MISSING = (
    ("Rattle and AnTT", "Apache-2.0", "https://github.com/jonnyzzz/ij-rattle", "plugins/ij-rattle", "plugin"),
    ("Bazel plugin, hirschgarten", "Apache-2.0", "https://github.com/JetBrains/hirschgarten", "plugins/bazel-plugin, with the patches in ide/patches/bazel-plugin", "bazel"),
    ("intellij-aspect", "Apache-2.0", "https://github.com/JetBrains/intellij-aspect", "intellij.libraries.bazel.aspect.sdk.jar in plugins/bazel-plugin", "aspect"),
    ("libghostty-vt", "MIT", "https://github.com/JetBrains/ghostty", "plugins/terminal/libghostty-vt", "ghostty"),
    ("libffi", "MIT", "https://github.com/java-native-access/jna/tree/5.19.1/native/libffi", "JNA's native library", "jna"),
    ("Skia", "BSD-3-Clause", "https://github.com/JetBrains/skia", "Skiko's native library", "skia"),
    ("Chromium", "BSD-3-Clause AND LicenseRef-Chromium-Credits", "https://chromium.googlesource.com/chromium/src", "CEF's library, in plugins/jcef-plugin", "chromium"),
    ("Blink, in Chromium", "BSD-3-Clause AND LGPL-2.0-or-later AND LGPL-2.1-or-later", "https://chromium.googlesource.com/chromium/src", "CEF's library, in plugins/jcef-plugin", "chromium"),
    ("FFmpeg, in Chromium", "LGPL-2.1-or-later", "https://chromium.googlesource.com/chromium/third_party/ffmpeg", "CEF's library, in plugins/jcef-plugin", "ffmpeg"),
    ("MDN Web Docs", "CC-BY-SA-2.5", "https://github.com/mdn/content", "com/intellij/documentation/mdn in intellij.xml.psi.impl.jar, converted by JetBrains", None),
)
AGREEMENT = "LicenseRef-JetBrains-User-Agreement"

folder, platform = map(pathlib.Path, sys.argv[1:])
here = pathlib.Path(__file__).parent
pinned = (here / "versions.properties").read_text()
sources = (here / "sources.txt").read_text()
copyleft = (here / "legal/SOURCES.txt").read_text()
versions = dict(re.findall(r"^([\w.]+)=(.*)$", (platform / "build/dependencies/dependencies.properties").read_text(), re.M))
bazel_module = (platform.parent / "bazel-plugin/MODULE.bazel").read_text()
VERSIONS = {
    "plugin": os.environ.get("RATTLE_VERSION", "1.0"),
    "bazel": re.search(r"^bazel\.commit=(\w+)", pinned, re.M)[1],
    "aspect": re.search(r'commit = "(\w+)",\s*remote = "https://github.com/JetBrains/intellij-aspect', bazel_module)[1],
    "ghostty": versions["libGhosttyVtVersion"],
    "jna": "as in JNA 5.19.1",
    "skia": "m156-24300fbbcb",
    "chromium": re.search(r"^chromium-([\d.]+)-lite", sources, re.M)[1],
    "ffmpeg": re.search(r"^ffmpeg-(\w{40})", sources, re.M)[1],
}
files = sorted(folder.glob("*.spdx.json"))
if not files: sys.exit(f"No SPDX files in {folder}")
for file in files:
    document = json.loads(file.read_text())
    unknown = []
    archive = document["name"]
    main = document["packages"][0]
    if main["name"] != archive: sys.exit(f"{file.name}: the first package is {main['name']}")
    main |= {"licenseDeclared": BUILDS["licenseId"], "licenseConcluded": "NOASSERTION",
             "downloadLocation": f"https://github.com/jonnyzzz/ij-rattle/releases/download/ide-v{VERSIONS['plugin']}/{archive}"}
    place = {}
    for item in document["files"] + document["packages"]:
        path = item.get("fileName", item.get("name", ""))
        for jar, license in JARS.items():
            if path.endswith(jar):
                item["licenseConcluded"] = license
                if "licenseDeclared" in item: item["licenseDeclared"] = license
                place[jar] = path
    if set(place) != set(JARS): sys.exit(f"{file.name}: not found: {set(JARS) - set(place)}")
    for package in document["packages"]:
        name = package["name"]
        version = package.get("versionInfo", "")
        if re.search("EPL|MPL|CDDL", package.get("licenseDeclared", "")) and ":" in name:
            source = f"{name.split(':')[1]}-{version}-sources.jar"
            if source not in copyleft: sys.exit(f"{file.name}: legal/SOURCES.txt has no address for {source}")
        if AGREEMENT in (package.get("licenseDeclared"), package.get("licenseConcluded")):
            if name not in OPEN:
                unknown.append(name)
                continue
            package["licenseDeclared"] = package["licenseConcluded"] = "Apache-2.0"
            package["licenseComments"] = f"Source of the license: {OPEN[name]}"
        if name == "OpenJDK":
            package |= {"versionInfo": versions["runtimeBuild"], "licenseDeclared": "GPL-2.0-only WITH Classpath-exception-2.0",
                        "sourceInfo": f"Tag jbr-release-{versions['runtimeBuild']} of https://github.com/JetBrains/JetBrainsRuntime"}
        elif name == "Java Chromium Embedded Framework" or name.startswith("cef_binary_"):
            package |= {"name": "JCEF" if name.startswith("Java") else "CEF and Chromium, in JCEF", "versionInfo": versions["jcefBuild"],
                        "downloadLocation": "NOASSERTION", "licenseDeclared": "BSD-3-Clause" if name.startswith("Java") else "NOASSERTION",
                        "sourceInfo": "See ide/sources.txt in https://github.com/jonnyzzz/ij-rattle, and license/chromium-credits.html"}
        if all(package.get(key, "NOASSERTION") in ("NOASSERTION", "NONE") for key in ("licenseDeclared", "licenseConcluded")):
            if package["name"] not in UNNAMED: sys.exit(f"{file.name}: no license for {package['name']}. Find it out, and add it to UNNAMED")
            package["licenseDeclared"] = package["licenseConcluded"] = UNNAMED[package["name"]]
    if unknown: sys.exit(f"{file.name}: libraries of JetBrains whose license nobody has checked: {', '.join(unknown)}")
    for number, (name, license, address, place, version) in enumerate(MISSING):
        document["packages"].append({
            "SPDXID": f"SPDXRef-ratchet-ide-{number}", "name": name, "licenseDeclared": license, "licenseConcluded": license, "homepage": address,
            "downloadLocation": "NOASSERTION", "copyrightText": "NOASSERTION", "filesAnalyzed": False, "comment": f"In {place}"}
            | ({"versionInfo": VERSIONS[version]} if version else {}))
        document["relationships"].append({"spdxElementId": "SPDXRef-DOCUMENT", "relationshipType": "DESCRIBES",
                                          "relatedSpdxElement": f"SPDXRef-ratchet-ide-{number}"})
    document["hasExtractedLicensingInfos"] = [e for e in document.get("hasExtractedLicensingInfos", []) if e["licenseId"] not in (AGREEMENT, CHROMIUM["licenseId"], BUILDS["licenseId"])] + [CHROMIUM, BUILDS]
    text = json.dumps(document, indent=1, ensure_ascii=False)
    if AGREEMENT in text: sys.exit(f"{file.name} still names JetBrains' user agreement")
    file.write_text(text)
    print(f"{file.name}: {len(document['packages'])} packages")
