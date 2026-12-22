#!/usr/bin/env python3
"""Moves versions.properties to the newest stable build of the platform's line, such as 263, if there is one.

It prints what changed as "platform.build=<old> -> <new>", and nothing if all is up to date.

The tags idea/263.X.Y are also on previews. A stable build is one whose commit has a tag of a release too, such as
idea/2026.3.2. The Android modules have the same tags. The Bazel plugin has a branch 263.X for each platform branch.
"""
import pathlib
import re
import subprocess

FILE = pathlib.Path(__file__).with_name("versions.properties")


def refs(repository, *patterns):
    lines = subprocess.run(["git", "ls-remote", repository, *patterns], check=True, capture_output=True, text=True).stdout
    found = {}
    for commit, ref in (line.split("\t") for line in lines.splitlines()):
        # An annotated tag has a second line with its commit
        found[ref.removesuffix("^{}")] = commit
    return found


def numbers(build): return tuple(map(int, build.split(".")))


def main():
    text = FILE.read_text()
    old = dict(re.findall(r"^([\w.]+)=(.*)$", text, re.M))
    line = old["platform.build"].split(".")[0]
    release = f"20{line[:2]}.{line[2]}"

    tags = refs(old["platform.repository"], f"refs/tags/idea/{line}.*", f"refs/tags/idea/{release}*")
    stable = {commit for ref, commit in tags.items() if re.fullmatch(rf"refs/tags/idea/{re.escape(release)}(\.\d+)*", ref)}
    builds = {match[1]: commit for ref, commit in tags.items()
              if (match := re.fullmatch(r"refs/tags/idea/(\d+\.\d+\.\d+)", ref)) and match[1].startswith(line + ".") and commit in stable}
    build = max(builds, key=numbers)
    if numbers(build) < numbers(old["platform.build"]): raise SystemExit(f"The newest stable build {build} is older than ours")

    new = {"platform.build": build, "platform.commit": builds[build],
           "android.commit": refs(old["android.repository"], f"refs/tags/idea/{build}*")[f"refs/tags/idea/{build}"]}
    branch = f"refs/heads/{build.rsplit('.', 1)[0]}"
    new["bazel.commit"] = refs(old["bazel.repository"], branch)[branch]

    for key, value in new.items():
        if old[key] == value: continue
        text = re.sub(rf"^{re.escape(key)}=.*$", f"{key}={value}", text, flags=re.M)
        print(f"{key}={old[key]} -> {value}")
    name = next(ref.rsplit("/", 1)[1] for ref, commit in tags.items()
                if commit == builds[build] and re.fullmatch(rf"refs/tags/idea/{re.escape(release)}(\.\d+)*", ref))
    text = re.sub(r"^# IntelliJ Platform \S+\. Its", f"# IntelliJ Platform {name}. Its", text, flags=re.M)
    FILE.write_text(text)


main()
