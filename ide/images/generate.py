#!/usr/bin/env python3
"""Makes the pictures for the splash screen, the launchers and the installers from the two SVG files here.

Run it by hand after changing them, on macOS with Google Chrome, and commit the results in images/generated.
It uses nothing but our own SVGs and a font of the system for the text in the splash screen.
"""
import pathlib, struct, subprocess, tempfile, zlib

HERE = pathlib.Path(__file__).parent
OUT = HERE / "generated"
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
BIG, SMALL = ((HERE / name).read_text() for name in ("ratchet_ide.svg", "ratchet_ide_16.svg"))


def shot(html, width, height, file, scale=1):
    with tempfile.TemporaryDirectory() as folder:
        page = pathlib.Path(folder, "page.html")
        page.write_text(f"<meta charset=utf-8><style>*{{margin:0}}body{{width:{width}px;height:{height}px;overflow:hidden;"
                        f"font-family:-apple-system,sans-serif}}</style>{html}")
        subprocess.run([CHROME, "--headless=new", f"--user-data-dir={folder}/chrome", "--hide-scrollbars",
                        "--default-background-color=00000000", f"--force-device-scale-factor={scale}",
                        f"--window-size={width},{height}", f"--screenshot={file}", page.as_uri()],
                       check=True, capture_output=True)


def icon(size, file):
    svg = SMALL if size <= 24 else BIG
    shot(f"<div style='width:{size}px;height:{size}px'>{svg.replace('<svg ', '<svg style=width:100%;height:100% ', 1)}</div>",
         max(size, 1), size, file)


def pixels(png):
    """The rows of an 8-bit RGB or RGBA PNG, as lists of (r, g, b, a)."""
    data, at, idat = png.read_bytes(), 8, b""
    while at < len(data):
        length, kind = struct.unpack(">I4s", data[at:at + 8])
        body = data[at + 8:at + 8 + length]
        if kind == b"IHDR": width, height, _, color = struct.unpack(">IIBB", body[:10])
        if kind == b"IDAT": idat += body
        at += 12 + length
    step, raw, rows, before = {2: 3, 6: 4}[color], zlib.decompress(idat), [], None
    for y in range(height):
        start = y * (width * step + 1)
        how, row = raw[start], bytearray(raw[start + 1:start + 1 + width * step])
        up = before or bytearray(len(row))
        for i in range(len(row)):
            left, corner = (row[i - step], up[i - step]) if i >= step else (0, 0)
            guess = left + up[i] - corner
            paeth = min((left, up[i], corner), key=lambda v: abs(guess - v))
            row[i] = (row[i] + (0, left, up[i], (left + up[i]) // 2, paeth)[how]) & 255
        before = row
        rows.append([tuple(row[i:i + step]) + ((255,) if step == 3 else ()) for i in range(0, len(row), step)])
    return rows


def ico(sizes, file, folder):
    images = []
    for size in sizes:
        icon(size, folder / f"{size}.png")
        images.append((folder / f"{size}.png").read_bytes())
    head, at = struct.pack("<HHH", 0, 1, len(sizes)), 6 + 16 * len(sizes)
    for size, image in zip(sizes, images):
        head += struct.pack("<BBBBHHII", size % 256, size % 256, 0, 0, 1, 32, len(image), at)
        at += len(image)
    file.write_bytes(head + b"".join(images))


def bmp(html, width, height, file, folder):
    shot(html, width, height, folder / "bmp.png")
    body = b""
    for row in reversed(pixels(folder / "bmp.png")):
        line = b"".join(bytes((b, g, r)) for r, g, b, _ in row)
        body += line + b"\0" * (-len(line) % 4)
    file.write_bytes(struct.pack("<2sIHHIIiiHHIIiiII", b"BM", 54 + len(body), 0, 0, 54, 40, width, height, 1, 24, 0,
                                 len(body), 2835, 2835, 0, 0) + body)


def placed(size, style):
    return f"<div style='position:absolute;width:{size}px;height:{size}px;{style}'>{BIG.replace('<svg ', '<svg style=width:100%;height:100% ', 1)}</div>"


def main():
    for folder in ("resources", "linux", "mac", "win"): (OUT / folder).mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as temp:
        temp = pathlib.Path(temp)
        # Who made what: the platform and the language are the work of others, and open source
        splash = ("<div style='position:absolute;inset:0;background:#17212b'></div>" + placed(96, "left:44px;top:28px") +
                  "<div style='position:absolute;left:52px;top:136px;color:#fff;font-size:48px;font-weight:700;letter-spacing:-1.500px'>Ratchet IDE</div>"
                  "<div style='position:absolute;left:54px;top:202px;color:#b9c6d2;font-size:18px;line-height:1.450'>An unofficial IDE for Rattle and AnTT<br>by jonnyzzz.com · ratchet-ide.dev</div>"
                  "<div style='position:absolute;left:54px;right:54px;top:274px;border-top:1px solid #3a4a59;padding-top:14px;color:#b9c6d2;font-size:15px;line-height:1.500'>"
                  "Built on the open-source IntelliJ Community by JetBrains<br><span style='color:#6cb8ea'>github.com/JetBrains/intellij-community</span><br>"
                  "Rattle is an open-source language by Anthropic<br><span style='color:#6cb8ea'>github.com/anthropics/rattle</span></div>")
        for scale, suffix in ((1, ""), (2, "@2x")):
            shot(splash, 640, 400, OUT / f"resources/ratchet_ide_logo{suffix}.png", scale)
        icon(128, OUT / "linux/product_128.png")

        iconset = temp / "product.iconset"
        iconset.mkdir()
        for size in (16, 32, 128, 256, 512):
            icon(size, iconset / f"icon_{size}x{size}.png")
            icon(size * 2, iconset / f"icon_{size}x{size}@2x.png")
        subprocess.run(["iconutil", "-c", "icns", iconset, "-o", OUT / "mac/product.icns"], check=True)
        shot("<div style='position:absolute;inset:0;background:#eef3f7'></div>"
             "<div style='position:absolute;left:0;right:0;top:128px;text-align:center;font-size:34px;color:#1b6d9c'>→</div>",
             455, 296, temp / "dmg.png")
        subprocess.run(["sips", "-s", "format", "tiff", temp / "dmg.png", "--out", OUT / "mac/dmg_background.tiff"],
                       check=True, capture_output=True)

        ico((16, 20, 24, 32, 40, 48, 64, 256), OUT / "win/product.ico", temp)
        for name in ("install", "uninstall"): ico((16, 24, 32, 48), OUT / f"win/{name}.ico", temp)
        bmp("<div style='position:absolute;inset:0;background:#fff'></div>" + placed(44, "right:8px;top:6px"), 150, 57,
            OUT / "win/headerlogo.bmp", temp)
        bmp("<div style='position:absolute;inset:0;background:#17212b'></div>" + placed(96, "left:34px;top:60px"), 164, 314,
            OUT / "win/logo.bmp", temp)


main()
