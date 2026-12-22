#!/usr/bin/env python3
"""Adds modules to the platform's .idea/modules.xml, in the order that its own tool keeps: by the name of the .iml file.

    register.py <modules.xml> <path of an .iml file from the root>...
"""
import pathlib
import re
import sys

file = pathlib.Path(sys.argv[1])
text = file.read_text()
start = text.index("<modules>") + len("<modules>\n")
end = text.index("    </modules>")
lines = text[start:end].splitlines()
for path in sys.argv[2:]:
    url = f"$PROJECT_DIR$/{path}"
    line = f'      <module fileurl="file://{url}" filepath="{url}" />'
    if line not in lines: lines.append(line)
lines.sort(key=lambda line: re.search(r'([^/"]+)\.iml" />', line).group(1))
file.write_text(text[:start] + "\n".join(lines) + "\n" + text[end:])
