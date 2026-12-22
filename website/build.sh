#!/bin/sh
# Makes the website in build/website: this folder's files, the plugin's icon and the screenshots that the README has too
set -eu
cd "$(dirname "$0")/.."
out=build/website
rm -rf "$out"
mkdir -p "$out/screenshots"
cp website/*.html website/style.css "$out/"
cp src/main/resources/META-INF/pluginIcon.svg "$out/icon.svg"
cp src/main/resources/icons/antt.svg "$out/antt.svg"
cp docs/screenshots/*.png "$out/screenshots/"

# A link to a file or a place in the page that isn't there fails the build. So does a text that still has to be filled in
for page in "$out"/*.html; do
  if grep -n '@[A-Z]*@' "$page"; then echo "Not filled in: $page" >&2; exit 1; fi
  for link in $(grep -oE '(href|src)="[^"]+"' "$page" | cut -d'"' -f2 | sort -u); do
    case "$link" in
      https:*|mailto:*) ;;
      '#'*) grep -q "id=\"${link#?}\"" "$page" || { echo "No such place: $link" >&2; exit 1; } ;;
      *'#'*) grep -q "id=\"${link#*#}\"" "$out/${link%%#*}" || { echo "No such place: $link" >&2; exit 1; } ;;
      *) test -f "$out/$link" || { echo "No such file: $link" >&2; exit 1; } ;;
    esac
  done
done

# Cloudflare and browsers keep the styles for hours. A new address for changed styles gets them at once
sum=$(cksum < "$out/style.css" | cut -d' ' -f1)
for page in website/*.html; do
  sed "s/href=\"style.css\"/href=\"style.css?$sum\"/" "$page" > "$out/${page#website/}"
  grep -q "style.css?$sum" "$out/${page#website/}" || { echo "No link to style.css in $page" >&2; exit 1; }
done
echo "The website is in $out"
