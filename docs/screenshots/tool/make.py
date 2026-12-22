#!/usr/bin/env python3
"""Makes a screenshot of the plugin in a real IDE, on Rattle's own examples from the tests.

    make.py <Ratchet IDE.app> <the plugin's ZIP> <file in the examples> <line> <picture.png> [<text>]

With a text, it shows the completion behind the first such text from that line on.

Build the plugin with a version above the one in the IDE: ./gradlew buildPlugin -PpluginVersion=1.999
Only for macOS. Settings and the project are in a new temporary folder, so an installed IDE isn't affected.
"""
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile

WAIT = 15  # Seconds, for the highlighting and the counts


def main():
    ide, plugin, file, line, picture = sys.argv[1:6]
    ide, picture = pathlib.Path(ide).resolve(), pathlib.Path(picture).resolve()
    here = pathlib.Path(__file__).resolve().parent
    temp = pathlib.Path(tempfile.mkdtemp(prefix="rattle-shot-")).resolve()  # /var is a link on macOS, and a file opened through it could be outside the project
    options, plugins, project = temp / "config/options", temp / "plugins", temp / "examples"
    options.mkdir(parents=True)
    shutil.copytree(here.parents[2] / "src/test/testData/rattle/rattle/examples", project)
    # The icons for running something need Bazel's root, which would also start a sync of the Bazel plugin
    (project / "MODULE.bazel").touch()
    (temp / "config/disabled_plugins.txt").write_text("org.jetbrains.bazel\n")

    # It takes the place of the one in the IDE, if its version is higher
    contents = ide / "Contents"
    with zipfile.ZipFile(plugin) as archive: archive.extractall(plugins)

    classes, shot = temp / "classes", plugins / "shot/lib/shot.jar"
    shot.parent.mkdir(parents=True)
    arguments = temp / "javac.txt"
    arguments.write_text('-cp "' + os.pathsep.join(str(jar) for jar in (contents / "lib").rglob("*.jar")) + '"\n')
    subprocess.run([contents / "jbr/Contents/Home/bin/javac", "-proc:none", "-nowarn", "-Xlint:none", "-d", classes, f"@{arguments}", here / "Shot.java"], check=True)
    with zipfile.ZipFile(shot, "w") as jar:
        for compiled in classes.rglob("*.class"): jar.write(compiled, compiled.relative_to(classes))
        jar.writestr("META-INF/plugin.xml", '<idea-plugin><id>shot</id><name>Shot</name><vendor>-</vendor><version>1</version><depends>com.intellij.modules.platform</depends>'
                     '<extensions defaultExtensionNs="com.intellij"><postStartupActivity implementation="Shot"/></extensions></idea-plugin>')

    (temp / "idea.properties").write_text("".join(f"idea.{name}.path={temp / name}\n" for name in ("config", "system", "plugins", "log")))
    (options / "ratchet-ide.xml").write_text('<application><component name="RatchetIde"><option name="acceptedTerms" value="1"/>'
                                             '<option name="use" value="PERSONAL"/></component></application>')
    # No question about usage statistics in the picture
    (options / "other.xml").write_text('<application><component name="PropertyService"><![CDATA[{"keyToString": {"com.jonnyzzz.rattle.analytics": "no"}}]]></component></application>')
    environment = os.environ | {"RATCHET_IDE_PROPERTIES": str(temp / "idea.properties"), "JAVA_TOOL_OPTIONS": "-Didea.trust.all.projects=true", "DO_NOT_TRACK": "1",
                                "SHOT_FILE": str(project / file), "SHOT_LINE": line, "SHOT_WAIT": str(WAIT), "SHOT_OUT": str(picture)}
    if len(sys.argv) > 6: environment["SHOT_COMPLETE"] = sys.argv[6]
    picture.unlink(missing_ok=True)
    with open(temp / "output.txt", "wb") as output:
        running = subprocess.Popen([next((contents / "MacOS").iterdir()), project], env=environment, stdout=output, stderr=output)
        try:
            for _ in range(90):
                time.sleep(1)
                if picture.exists() or running.poll() is not None: break
            time.sleep(1)
        finally:
            running.terminate()
            running.wait(20)
    if not picture.exists(): sys.exit(f"No picture. See {temp}/log/idea.log")
    print(picture)
    shutil.rmtree(temp)


main()
