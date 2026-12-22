#!/bin/sh
# Makes the website in build/website: this folder's files, the plugin's icon and the screenshots that the README has too
set -eu
cd "$(dirname "$0")/.."
out=build/website
rm -rf "$out"
mkdir -p "$out/screenshots"
cp website/index.html website/style.css "$out/"
cp src/main/resources/META-INF/pluginIcon.svg "$out/icon.svg"
cp src/main/resources/icons/antt.svg "$out/antt.svg"
cp docs/screenshots/*.png "$out/screenshots/"

# A link to a file or a place in the page that isn't there fails the build
for link in $(grep -oE '(href|src)="[^"]+"' "$out/index.html" | cut -d'"' -f2 | sort -u); do
  case "$link" in
    https:*) ;;
    '#'*) grep -q "id=\"${link#?}\"" "$out/index.html" || { echo "No such place: $link" >&2; exit 1; } ;;
    *) test -f "$out/$link" || { echo "No such file: $link" >&2; exit 1; } ;;
  esac
done

# Cloudflare and browsers keep the styles for hours. A new address for changed styles gets them at once
sum=$(cksum < "$out/style.css" | cut -d' ' -f1)
sed "s/href=\"style.css\"/href=\"style.css?$sum\"/" website/index.html > "$out/index.html"
grep -q "style.css?$sum" "$out/index.html" || { echo "No link to style.css" >&2; exit 1; }
echo "The website is in $out"
