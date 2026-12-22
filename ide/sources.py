#!/usr/bin/env python3
"""Downloads the sources in sources.txt for a release.

    sources.py <the folder of intellij-community> <the folder for the archives>
    sources.py <the folder of intellij-community>              only checks the versions
"""
import pathlib
import re
import subprocess
import sys

platform = pathlib.Path(sys.argv[1])
lines = [line for line in pathlib.Path(__file__).with_name("sources.txt").read_text().splitlines() if line and line[0] != "#"]
sources = dict(map(str.strip, line.split("|")) for line in lines)
names = " ".join(sources)

properties = dict(re.findall(r"^([\w.]+)=(.*)$", (platform / "build/dependencies/dependencies.properties").read_text(), re.M))
maven = subprocess.run(["git", "-C", platform, "grep", "-hoE", 'maven-id="[^"]+"', "--", "*.iml", "*.xml"],
                       capture_output=True, text=True, check=True).stdout
expected = {"jetbrains-runtime-" + properties["runtimeBuild"], "jcef-" + properties["jcefBuild"]}
for name in ("trove4j", "java-compatibility", "java-atk-wrapper"):
    versions = set(re.findall(rf'maven-id="[^":]+:(?:intellij-deps-)?{name}:([^":]+)"', maven))
    if not versions: sys.exit(f"The platform has no {name} any more: see sources.txt")
    expected |= {f"{name}-{version}" for version in versions}
missing = [name for name in expected if name not in names]
if missing: sys.exit(f"sources.txt has other versions than the platform, which has {', '.join(sorted(missing))}")
print("The versions in sources.txt are those of the platform")

if len(sys.argv) > 2:
    folder = pathlib.Path(sys.argv[2])
    folder.mkdir(parents=True, exist_ok=True)
    for name, address in sources.items():
        subprocess.run(["curl", "-fsSL", "--retry", "5", "--retry-all-errors", "-o", folder / name, address], check=True)
        # Also reads each archive to its end
        files = subprocess.run(["tar", "tf", folder / name], check=True, capture_output=True, text=True).stdout.count("\n")
        if files < 20: sys.exit(f"{name} has only {files} files")
        print(f"{(folder / name).stat().st_size:>12} {name}")
