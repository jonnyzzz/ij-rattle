#!/usr/bin/env python3
"""Makes the gift cards from the theorems in website/proofs/src.

gifts.py              checks the lines at the top of each file, and writes proofs/src/Lib.antt, which antt needs
gifts.py FOLDER       also writes gift.html and a page for each theorem into the built website
gifts.py --pictures   draws website/cards/*.png from the built website, with Chrome
"""
import functools
import html
import http.server
import itertools
import json
import os
import re
import shutil
import subprocess
import sys
import threading
import urllib.parse
from pathlib import Path

HERE = Path(__file__).resolve().parent
PROOFS = HERE / "proofs"
BUILT = HERE.parent / "build" / "website"
SITE = "https://ratchet-ide.dev/"
PROJECT = "https://github.com/jonnyzzz/ij-rattle"
LIMITS = {"says": 70, "theorem": 32, "plain": 220, "picture": 10, "by": 39}
PICTURES = {"dolls", "globe", "birds", "mirror", "stockings"}


def header(text):
    return dict(re.findall(r"^-- (says|theorem|plain|picture|by): *(.*?) *$", text, re.M))


def colored(path, proof):
    """The proof as pairs of a color and a text. The plugin's GiftsTest writes the colors, so that the page has the plugin's own."""
    colors = PROOFS / "colors" / f"{path.stem}.txt"
    if not colors.is_file():
        return [["", proof]]
    lines = [line.split(" ", 1) for line in colors.read_text(encoding="utf-8").splitlines()]
    parts = [["" if color == "-" else color.lower(), text.replace("\\s", " ").replace("\\n", "\n")] for color, text in lines]
    if "".join(text for _, text in parts) != proof:
        sys.exit(f"colors/{path.stem}.txt is of an older proof. See website/proofs/README.md")
    return parts


def part_of(parts, statement):
    """The statement, with its colors, or None if the proof doesn't have it."""
    whole = "".join(text for _, text in parts)
    start = whole.find(statement)
    if start < 0:
        return None
    found, position = [], 0
    for color, text in parts:
        here = text[max(0, start - position):max(0, start + len(statement) - position)]
        if here:
            found.append([color, here])
        position += len(text)
    return found


def read(path, template):
    text = path.read_text(encoding="utf-8")
    gift = header(text)

    def refuse(why):
        sys.exit(f"{path.name}: {why}. See website/proofs/README.md")

    if not re.fullmatch(r"[A-Z][A-Za-z0-9]*", path.stem):
        refuse("the file's name has to be UpperCamelCase, such as NextYear.antt")
    for key, limit in LIMITS.items():
        value = gift.get(key, "")
        if not value and key != "by":
            refuse(f'there is no line "-- {key}: ..."')
        if len(value) > limit:
            refuse(f'"{key}" has {len(value)} characters, and {limit} fit')
        if value and key in ("says", "plain", "by") and value == template[key]:
            refuse(f'"{key}" is still the template\'s')
    if gift["picture"] not in PICTURES:
        refuse(f'"picture" has to be one of {", ".join(sorted(PICTURES))}')
    if gift.get("by") and not re.fullmatch(r"[A-Za-z0-9](-?[A-Za-z0-9])*", gift["by"]):
        refuse('"by" has to be a name on GitHub, without @')
    last = text.rfind("\npub ")
    if last < 0:
        refuse('no definition is "pub"')
    gift["proof"] = text[last:].strip().removeprefix("pub ")
    gift["parts"] = colored(path, gift["proof"])
    statement = part_of(gift["parts"], gift["theorem"])
    if statement is None:
        refuse('"theorem" has to stand in the last definition, exactly as it is there')
    gift["statement"] = statement
    gift["slug"] = re.sub(r"(?<!^)(?=[A-Z])", "-", path.stem).lower()
    gift["file"] = f"{PROJECT}/blob/main/website/proofs/src/{path.name}"
    return gift


def write_pages(gifts, out):
    page = (HERE / "gift.html").read_text(encoding="utf-8")

    def put(text, old, new):
        if old not in text:
            sys.exit(f"gift.html has no {old}")
        return text.replace(old, new)

    # Inside a script element, only < could end it early
    page = put(page, "<!-- gifts -->", json.dumps(gifts, ensure_ascii=False).replace("<", "\\u003c"))
    template = urllib.parse.urlencode({"filename": "MyTheorem.antt", "value": (PROOFS / "template.antt").read_text(encoding="utf-8")})
    page = put(page, "NEW-THEOREM", html.escape(f"{PROJECT}/new/main/website/proofs/src?{template}"))
    (out / "gift.html").write_text(page, encoding="utf-8")
    for gift in gifts:
        name = f"gift-{gift['slug']}"
        says = html.escape(gift["says"])
        one = put(page, "<title>A proof, as a gift</title>", f"<title>{says}</title>")
        one = put(one, 'og:title" content="A proof, as a gift"', f'og:title" content="For you: {says}"')
        one = put(one, f'{SITE}gift.html"', f'{SITE}{name}.html"')
        one = put(one, 'data-gift=""', f'data-gift="{gift["slug"]}"')
        if (out / "cards" / f"{gift['slug']}-you.png").is_file():
            one = put(one, f"{SITE}cards/next-year-you.png", f"{SITE}cards/{gift['slug']}-you.png")
        else:
            print(f"No picture yet for {name}.html: see website/proofs/README.md")
        (out / f"{name}.html").write_text(one, encoding="utf-8")


def draw(gifts):
    names = ["google-chrome", "chromium", "chrome", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"]
    chrome = os.environ.get("CHROME") or next(filter(None, map(shutil.which, names)), None)
    if not chrome:
        sys.exit("Chrome isn't there. Set CHROME to its path")
    if not (BUILT / "gift.html").is_file():
        sys.exit("Run website/build.sh first")

    class Quiet(http.server.SimpleHTTPRequestHandler):
        def log_message(self, *_):
            pass

    (HERE / "cards").mkdir(exist_ok=True)
    with http.server.ThreadingHTTPServer(("127.0.0.1", 0), functools.partial(Quiet, directory=BUILT)) as server:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        for gift, kind in itertools.product(gifts, ["you", "plain"]):
            picture = HERE / "cards" / f"{gift['slug']}-{kind}.png"
            address = f"http://127.0.0.1:{server.server_port}/gift-{gift['slug']}.html#picture-{kind}"
            subprocess.run([chrome, "--headless", "--no-sandbox", "--hide-scrollbars", "--force-device-scale-factor=1", "--window-size=1200,630",
                            "--virtual-time-budget=4000", f"--screenshot={picture}", address], check=True, stderr=subprocess.DEVNULL)
            print(picture)
        server.shutdown()


def main():
    template = header((PROOFS / "template.antt").read_text(encoding="utf-8"))
    files = sorted(path for path in (PROOFS / "src").glob("*.antt") if path.name != "Lib.antt")
    gifts = [read(path, template) for path in files]
    (PROOFS / "src" / "Lib.antt").write_text("".join(f"pub mod {path.stem}\n" for path in files), encoding="utf-8")
    if sys.argv[1:] == ["--pictures"]:
        draw(gifts)
    elif sys.argv[1:]:
        write_pages(gifts, Path(sys.argv[1]))


main()
