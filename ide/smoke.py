#!/usr/bin/env python3
"""Starts a built Ratchet IDE on the system that it is for, and fails if it doesn't work.

    smoke.py <the unpacked IDE: "Ratchet IDE.app", or the folder with bin/>

1. It asks the IDE for its bundled plugins, and compares them with the list in verify.py.
2. It installs a small plugin, test/probe, that uses our plugin on a project: languages, colors, Go to Declaration, Find Usages,
   documentation, completion and the structure view.
3. It opens a project with a .rt and an .antt file in the real, visible IDE, waits until its files are indexed, and looks for
   errors in the log. Linux needs a display, such as xvfb-run.

Settings, caches and logs are in a new temporary folder, so an installed Ratchet IDE isn't affected.
"""
import json
import os
import pathlib
import platform
import re
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile

from verify import PLUGINS

START_SECONDS = 180


def launcher(ide):
    system = platform.system()
    if system == "Darwin": return next((ide / "Contents/MacOS").iterdir())
    if system == "Windows": return ide / "bin/ratchet-ide64.exe"
    return ide / "bin/ratchet-ide"


def probe(ide, program, environment, temp):
    """Runs test/probe in the IDE. Its own Java runtime has the compiler."""
    source = pathlib.Path(__file__).resolve().parent / "test/probe"
    contents = ide / "Contents" if platform.system() == "Darwin" else ide
    java = contents / ("jbr/Contents/Home/bin" if platform.system() == "Darwin" else "jbr/bin")
    classes, installed = temp / "probe", temp / "plugins/ratchet-probe"
    jars = [*(contents / "lib").rglob("*.jar"), *(contents / "plugins/ij-rattle").rglob("*.jar")]
    # In a file, because the list is too long for a command line on Windows
    arguments = temp / "javac.txt"
    arguments.write_text('-cp "' + os.pathsep.join(jar.as_posix() for jar in jars) + '"\n', encoding="utf-8")
    subprocess.run([java / "javac", "-proc:none", "-nowarn", "-Xlint:none", "-d", classes, f"@{arguments}", source / "Probe.java"], check=True)
    (installed / "lib").mkdir(parents=True)
    with zipfile.ZipFile(installed / "lib/probe.jar", "w") as jar:
        for file in classes.rglob("*.class"): jar.write(file, file.relative_to(classes))
        jar.write(source / "META-INF/plugin.xml", "META-INF/plugin.xml")

    project, results = temp / "probed", temp / "probe.txt"
    for name, text in {"src/main.rt": "fn add(a: u32, b: u32) -> u32 {\n    a\n}\n\nfn main() {\n    let sum = add(1, 2);\n}\n",
                       "proofs/Main.antt": "-- A comment\npub same : (A : Type) → A → A\nsame A a = a\n"}.items():
        (project / name).parent.mkdir(parents=True, exist_ok=True)
        (project / name).write_text(text, encoding="utf-8")
    ran = subprocess.run([program, "ratchetProbe", project, results], timeout=START_SECONDS, capture_output=True, text=True, errors="replace",
                         env=environment | {"JAVA_TOOL_OPTIONS": "-Didea.trust.all.projects=true"})
    print(results.read_text(encoding="utf-8") if results.exists() else ran.stdout[-3000:] + ran.stderr[-3000:])
    if ran.returncode or not results.exists(): sys.exit(f"The plugin doesn't work in this IDE: {ran.returncode}")
    shutil.rmtree(installed)


def main():
    ide = pathlib.Path(sys.argv[1]).resolve()
    temp = pathlib.Path(tempfile.mkdtemp(prefix="ratchet-ide-smoke-"))
    log = temp / "log/idea.log"
    properties = temp / "idea.properties"
    properties.write_text("".join(f"idea.{name}.path={(temp / name).as_posix()}\n" for name in ("config", "system", "plugins", "log")))
    environment = os.environ | {"RATCHET_IDE_PROPERTIES": str(properties)}
    # As if a person had answered the questions of the first start. The IDE waits for the answers otherwise
    options = temp / "config/options"
    options.mkdir(parents=True, exist_ok=True)
    (options / "ratchet-ide.xml").write_text('<application><component name="RatchetIde"><option name="acceptedTerms" value="1"/>'
                                             '<option name="use" value="PERSONAL"/></component></application>')
    program = launcher(ide)
    print(f"{program}\nlogs: {log.parent}")

    listing = temp / "plugins.json"
    subprocess.run([program, "listBundledPlugins", listing], env=environment, check=True, timeout=START_SECONDS)
    found = {plugin if isinstance(plugin, str) else plugin["id"] for plugin in json.loads(listing.read_text())["plugins"]}
    if found - {"com.intellij"} != PLUGINS:
        sys.exit(f"Other plugins than expected. New: {sorted(found - PLUGINS)}, missing: {sorted(PLUGINS - found)}")
    print(f"{len(found)} bundled plugins, as expected")

    probe(ide, program, environment, temp)

    project = temp / "project"
    project.mkdir()
    (project / "main.rt").write_text("fn add(a: u32, b: u32) -> u32 {\n    a\n}\n")
    (project / "main.antt").write_text("def id : Type -> Type := fun x => x\n")
    text = ""
    # The first run has asked nothing, so the folder is trusted by a property and not by a dialog
    with open(temp / "output.txt", "wb") as output:
        ran = subprocess.Popen([program, project], env=environment | {"JAVA_TOOL_OPTIONS": "-Didea.trust.all.projects=true"},
                               stdout=output, stderr=subprocess.STDOUT)
        try:
            for _ in range(START_SECONDS):
                time.sleep(1)
                text = log.read_text(errors="replace") if log.exists() else ""
                if ran.poll() is not None: sys.exit(f"The IDE has quit with {ran.returncode}\n{text[-4000:]}")
                if re.search(r"(Finished|completed).{0,60}(scanning|indexing)|indexing.{0,40}(finished|completed)", text, re.I): break
            else: sys.exit(f"The project wasn't indexed in {START_SECONDS} seconds\n{text[-4000:]}")
            time.sleep(10)
            text = log.read_text(errors="replace")
        finally:
            ran.terminate()
            try: ran.wait(30)
            except subprocess.TimeoutExpired: ran.kill()

    errors = [line for line in text.splitlines() if re.search(r"\b(SEVERE|ERROR) - ", line)]
    if errors: sys.exit("Errors in the log:\n" + "\n".join(errors[:40]))
    for name in ("Rattle and AnTT", "Bazel", "Git"):
        if not re.search(rf"Loaded bundled plugins:.*\b{re.escape(name)}\b", text): sys.exit(f"The plugin {name} isn't loaded")
    print("The IDE has opened and indexed a project without errors")


main()
