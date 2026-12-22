#!/usr/bin/env python3
"""Corrects the SPDX files that the platform's build makes. It writes them for JetBrains' own products.

    spdx.py <the folder with the downloads> <the folder of intellij-community>

- It says that each library of JetBrains is under JetBrains' user agreement. Those in OPEN are under Apache 2.0. Another one is an
  error: find out its license first.
- It names old versions of OpenJDK, CEF and JCEF.
- It misses the Bazel plugin and its aspect, our plugin, Ghostty's library, and the documentation from MDN.
"""
import json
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
MISSING = (
    ("Rattle and AnTT", "Apache-2.0", "https://github.com/jonnyzzz/ij-rattle", "plugins/ij-rattle"),
    ("Bazel plugin, hirschgarten", "Apache-2.0", "https://github.com/JetBrains/hirschgarten", "plugins/bazel-plugin, at the commit in ide/versions.properties"),
    ("intellij-aspect", "Apache-2.0", "https://github.com/JetBrains/intellij-aspect", "intellij.libraries.bazel.aspect.sdk.jar in plugins/bazel-plugin"),
    ("libghostty-vt", "MIT", "https://github.com/ghostty-org/ghostty", "plugins/terminal/libghostty-vt"),
    ("MDN Web Docs", "CC-BY-SA-2.5", "https://github.com/mdn/content", "com/intellij/documentation/mdn in intellij.xml.psi.impl.jar, converted by JetBrains"),
)
AGREEMENT = "LicenseRef-JetBrains-User-Agreement"

folder, platform = map(pathlib.Path, sys.argv[1:])
versions = dict(re.findall(r"^([\w.]+)=(.*)$", (platform / "build/dependencies/dependencies.properties").read_text(), re.M))
files = sorted(folder.glob("*.spdx.json"))
if not files: sys.exit(f"No SPDX files in {folder}")
for file in files:
    document = json.loads(file.read_text())
    unknown = []
    for package in document["packages"]:
        name = package["name"]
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
    if unknown: sys.exit(f"{file.name}: libraries of JetBrains whose license nobody has checked: {', '.join(unknown)}")
    for number, (name, license, address, place) in enumerate(MISSING):
        document["packages"].append({
            "SPDXID": f"SPDXRef-ratchet-ide-{number}", "name": name, "licenseDeclared": license, "licenseConcluded": license, "homepage": address,
            "downloadLocation": "NOASSERTION", "copyrightText": "NOASSERTION", "filesAnalyzed": False, "comment": f"In {place}"})
        document["relationships"].append({"spdxElementId": "SPDXRef-DOCUMENT", "relationshipType": "DESCRIBES",
                                          "relatedSpdxElement": f"SPDXRef-ratchet-ide-{number}"})
    document["hasExtractedLicensingInfos"] = [e for e in document.get("hasExtractedLicensingInfos", []) if e["licenseId"] != AGREEMENT]
    text = json.dumps(document, indent=1, ensure_ascii=False)
    if AGREEMENT in text: sys.exit(f"{file.name} still names JetBrains' user agreement")
    file.write_text(text)
    print(f"{file.name}: {len(document['packages'])} packages")
