#!/usr/bin/env python3
"""Checks what is in a built Ratchet IDE, for the decisions in LEGAL.md. It fails if there is anything that nobody has approved.

    verify.py <the unpacked IDE: "Ratchet IDE.app", or the folder with bin/>

It reads the final files, including those inside JARs, so it doesn't rely on what the build says about itself:

- the bundled plugins are exactly PLUGINS
- each package of classes is in components.txt, which says what it is and under what license
- each native file is in components.txt too
- JetBrains' agreements and product logos aren't there, and no language models or fonts that aren't approved
- the runtime and the browser say that they are from exactly the sources in sources.txt
- the licenses, notices and the runtime's own license files are there

After an update of the platform it may report new components. Find out where each comes from and what its license is, and only
then add it.
"""
import fnmatch
import json
import pathlib
import re
import sys
import zipfile

PLUGINS = set("""
Git4Idea com.intellij.bookmarks com.intellij.grid com.intellij.modules.compose com.intellij.modules.jcef com.intellij.modules.jna
com.intellij.modules.json com.intellij.modules.pty4j com.intellij.navbar com.intellij.platform.images com.intellij.platform.serviceView
com.intellij.platform.tasks com.intellij.platform.testRunner com.intellij.platform.vcs com.intellij.problemsView com.intellij.properties
com.intellij.recentFiles com.intellij.structuralSearch com.intellij.structureView com.intellij.todo com.intellij.xml com.jetbrains.sh
com.jonnyzzz.rattle intellij.git.commit.modal intellij.java.aetherDependencyResolver.plugin org.editorconfig.editorconfigjetbrains
com.intellij.lsp.ui org.intellij.plugins.markdown org.jetbrains.bazel org.jetbrains.plugins.terminal org.jetbrains.plugins.yaml org.toml.lang
""".split())

# What the Bazel plugin may have besides org.jetbrains.bazel. Its build has IntelliJ IDEA Ultimate on its class path
BAZEL_PACKAGES = ("org/jetbrains/bazel/", "org/jetbrains/bsp/", "com/intellij/bazel/", "com/intellij/aspect/", "com/google/devtools/",
                  "com/fasterxml/jackson/")

FORBIDDEN = {
    "JetBrains' logo": r"(^|/)jetbrains(academy)?(_dark|@[^/]*)?\.(svg|png)$",
    "an agreement or a privacy policy of JetBrains": r"(^|/)(eua\w*|cwmGuestEua|privacy(Policy|Eap)\w*|consents)\.(html|json)$",
    "a logo of a JetBrains product": r"(^|/)(idea_logo\w*|\w*Banner(Logo)?|ideaUltimatePromo\w*|cwmLogo\w*|pycharm\w*|(idea|intellij[-_]?idea)[-_]?(ce|ic|iu)?(_16|@2x)?)"
                                     r"(@2x)?\.(png|svg|icns|ico)$",
    "a trained model": r"(\.(onnx|cbm|gguf|safetensors|tflite)|(^|/)model\.bin)$",
    "a font": r"\.(ttf|otf|woff2?)$",
    "data without a license": r"(^|/)(completionSpecs|sh_model)/",
}
# Files of others that we change have to say so: Apache License 2.0, section 4(b). Packaging drops the comments of a plugin.xml
CHANGED = b"Changed for Ratchet IDE by jonnyzzz.com"
CHANGED_FILES = {
    "plugins/terminal/lib/terminal.jar": ("META-INF/plugin.xml", "META-INF/terminal.xml"),
    "lib/intellij.platform.lang.impl.jar": ("com/intellij/util/indexing/diagnostic/presentation/res/logo.svg",),
    "plugins/bazel-plugin/lib/modules/intellij.libraries.bazel.aspect.sdk.jar": ("META-INF/CHANGES.txt",),
}
FORBIDDEN_TEXT = (b"JETBRAINS USER AGREEMENT", b"JETBRAINS OPEN-SOURCE BUILD TERMS", b"Toolbox Subscription Agreement")

LICENSE_FILES = ("LICENSE.txt", "NOTICE.txt", "SOURCES.txt", "license-texts.txt", "component-notices.txt", "chromium-credits.html", "cef-license.txt", "jcef-license.txt", "third-party-libraries.html", "third-party-libraries.json")
# Those of licenses.py, for files that have no license next to them
NOTICES = ("JNA", "libffi", "Skiko", "Skia", "Ghostty's terminal library", "winpty", "Windows Terminal")
LICENSES = {"Apache 2.0", "BSD 2-Clause", "BSD 3-Clause", "CDDL 1.1", "Creative Commons 2.5 Attribution", "EPL 1.0", "EPL 2.0",
            "Eclipse Distribution License 1.0", "GPL 2.0 + Classpath", "JDOM License", "LGPL 2.1", "MIT", "MPL 2.0", "OFL",
            "Public Domain (CC0)", "Unicode", "codehaus", "zlib/libpng"}

COMPONENTS = pathlib.Path(__file__).with_name("components.txt")


def components():
    """The patterns of components.txt by kind: package, native or file."""
    found = {}
    for line in COMPONENTS.read_text().splitlines():
        if not line.strip() or line.startswith("#"): continue
        kind, pattern, *_ = (part.strip() for part in line.split("|"))
        found.setdefault(kind, []).append(pattern)
    return found


def is_native(data):
    # A class file starts like a universal Mach-O file, which has the small number of its parts next
    if data[:4] == b"\xca\xfe\xba\xbe": return int.from_bytes(data[4:8], "big") < 20
    return data[:4] in (b"\x7fELF", b"\xcf\xfa\xed\xfe") or data[:2] == b"MZ"


def other_sources(root, is_mac):
    """The GPL and the LGPL ask for the sources of exactly these builds, so what they say of themselves has to be in sources.txt."""
    sources = pathlib.Path(__file__).with_name("sources.txt").read_text()
    def listed(pattern): return re.search(pattern, sources, re.M)[1]
    runtime = (root / ("jbr/Contents/Home/release" if is_mac else "jbr/release")).read_text()
    browser = (root / "plugins/jcef-plugin/jcef/jcef.version").read_text()
    problems = set()
    built = re.search(r"\.:git:([0-9a-f]{12,40})", runtime)
    if not built or not listed(r"^jetbrains-runtime-.*/([0-9a-f]{40})$").startswith(built[1]): problems.add(f"the runtime isn't from the commit in sources.txt: {built and built[1]}")
    if f'JCEF_COMMIT_HASH="{listed(r"^jcef-.*/([0-9a-f]{40})$")}"' not in browser: problems.add("JCEF isn't from the commit in sources.txt")
    if f"-g{listed(r'^cef-([0-9a-f]{40})')[:7]}-chromium-{listed(r'^chromium-([0-9.]+)-lite')}-" not in browser: problems.add("CEF or Chromium isn't the one in sources.txt")
    return problems


def main():
    ide = pathlib.Path(sys.argv[1])
    root = ide / "Contents" if (ide / "Contents").is_dir() else ide
    approved, problems, packages, plugins = components(), set(), {}, set()

    def check_file(place, name, data):
        base = name.rsplit("/", 1)[-1]
        for what, pattern in FORBIDDEN.items():
            if re.search(pattern, name, re.I) and not any(fnmatch.fnmatch(base, p) for p in approved.get("file", ())):
                problems.add(f"{what}: {name} in {place}")
        if name.endswith((".html", ".txt", ".md", ".json")) and base != "chromium-credits.html":
            for text in FORBIDDEN_TEXT:
                if text in data: problems.add(f"the text {text.decode()}: {name} in {place}")
        if is_native(data) and not any(fnmatch.fnmatch(base, p) for p in approved["native"]):
            problems.add(f"a native file that isn't approved: {name} in {place}")
        # LEGAL.md, decision 14: 0xaa64 is ARM in the header of a Windows file
        if base == "d3dcompiler_47.dll" and data[int.from_bytes(data[60:64], "little") + 4:][:2] == b"\x64\xaa":
            problems.add(f"Microsoft's list doesn't let us pass on {base} for ARM: {name} in {place}")

    for path in sorted(root.rglob("*")):
        relative = path.relative_to(root).as_posix()
        if relative.startswith("jbr/") or path.is_symlink() or not path.is_file(): continue
        if path.suffix != ".jar":
            check_file("the IDE", relative, path.read_bytes())
            continue
        with zipfile.ZipFile(path) as jar:
            for name in jar.namelist():
                if name.endswith("/"): continue
                if name.endswith(".class"):
                    package = re.sub(r"^META-INF/versions/\d+/", "", name).rpartition("/")[0]
                    packages.setdefault(package, relative)
                    if relative.startswith("plugins/bazel-plugin/") and not name.startswith(BAZEL_PACKAGES + ("META-INF/",)):
                        problems.add(f"a class in the Bazel plugin that isn't its own: {name} in {relative}")
                    continue
                data = jar.read(name)
                check_file(relative, name, data)
                # The name of before, with Anthropic's mark in it
                if re.search(rb"rattle[ -]ide\b", data, re.I): problems.add(f"the old name Rattle IDE: {name} in {relative}")
                if name == "META-INF/plugin.xml" and relative.startswith("plugins/"):
                    plugins.add(re.search(rb"<id>([^<]+)</id>", data)[1].decode())

    for package, jar in packages.items():
        if not any((package + "/").startswith(p + "/") for p in approved["package"]):
            problems.add(f"a package that isn't approved: {package} in {jar}")
    for plugin in sorted(plugins ^ PLUGINS):
        problems.add(f"the plugin {plugin} is {'new' if plugin in plugins else 'missing'}")

    for name in LICENSE_FILES:
        if not (root / "license" / name).is_file(): problems.add(f"no license/{name}")
    notices = (root / "license/component-notices.txt").read_text()
    for name in NOTICES:
        if name not in notices: problems.add(f"no license of {name} in license/component-notices.txt")
    if (root / "license/third-party-libraries.json").is_file():
        for library in json.loads((root / "license/third-party-libraries.json").read_text()):
            if library.get("license") not in LICENSES: problems.add(f"a license that isn't approved: {library}")
    legal = root / ("jbr/Contents/Home/legal" if ide != root else "jbr/legal")
    if not (legal / "java.base/LICENSE").is_file(): problems.add("no licenses of the runtime in jbr")

    for place, names in CHANGED_FILES.items():
        # unpack_bazel_plugin.py moves some modules one folder up
        path = next((p for p in (root / place, root / place.replace("/modules/", "/")) if p.is_file()), None)
        for name in names:
            if path is None or name not in zipfile.ZipFile(path).namelist() or CHANGED not in zipfile.ZipFile(path).read(name):
                problems.add(f"no notice of our change: {name} in {place}")

    problems |= other_sources(root, ide != root)

    # Marketplace is off: LEGAL.md, decision 9
    application = [zipfile.ZipFile(jar).read("idea/RatchetApplicationInfo.xml") for jar in root.glob("lib/**/*.jar")
                   if "idea/RatchetApplicationInfo.xml" in zipfile.ZipFile(jar).namelist()]
    if len(application) != 1 or b'<plugins url="https://no-marketplace.invalid"' not in application[0]: problems.add("JetBrains Marketplace isn't turned off")

    info = json.loads((root / ("Resources/product-info.json" if ide != root else "product-info.json")).read_text())
    if info["name"] != "Ratchet IDE": problems.add(f"the name is {info['name']}")
    if re.search(r"jetbrains|intellij|idea", info["productVendor"], re.I): problems.add(f"the vendor is {info['productVendor']}")

    if problems:
        print("\n".join(sorted(problems)))
        sys.exit(f"{len(problems)} problems")
    print(f"{info['name']} {info['version']}: {len(plugins)} plugins and {len(packages)} packages, all approved")


if __name__ == "__main__": main()
