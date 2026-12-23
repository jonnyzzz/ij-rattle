#!/bin/sh
# Makes the website in build/website: this folder's files, the plugin's icon and the screenshots that the README has too
set -eu
cd "$(dirname "$0")/.."
out=build/website
rm -rf "$out"
mkdir -p "$out/screenshots"
cp website/*.html website/*.css website/analytics.js website/gift.js website/gift-link.js website/gift-scenes.js "$out/"

# PostHog's script, from npm and with a fixed checksum. The website has a copy of its own, so that no page runs code from elsewhere.
# For a new version, change both lines and the import in analytics.js, and look at what it sends: privacy.html has to stay right
posthog=1.467.8
posthog_sum=42434441daeda64831ff8920d9ef105192cb9b8cabe576e29169aefd31b2030f
package=build/posthog-js-$posthog.tgz
[ -f "$package" ] || curl -fsSL --retry 5 --retry-all-errors -o "$package" "https://registry.npmjs.org/posthog-js/-/posthog-js-$posthog.tgz"
echo "$posthog_sum  $package" | shasum -a 256 -c - > /dev/null || { rm -f "$package"; echo "posthog-js has another checksum" >&2; exit 1; }
tar -xzOf "$package" package/dist/module.slim.no-external.js | sed '/^\/\/# sourceMappingURL=/d' > "$out/posthog-$posthog.js"
tar -xzOf "$package" package/LICENSE > "$out/posthog-license.txt"
grep -q "'./posthog-$posthog.js'" "$out/analytics.js" || { echo "analytics.js imports another version of PostHog's script" >&2; exit 1; }
cp src/main/resources/META-INF/pluginIcon.svg "$out/icon.svg"
cp src/main/resources/icons/antt.svg "$out/antt.svg"
# For Safari, messengers and bookmarks, which don't take the SVG. They are drawn from it: draw them again if it changes
cp website/favicon.ico website/apple-touch-icon.png "$out/"
cp docs/screenshots/*.png "$out/screenshots/"

# The gift cards: gift.html, and a page for each theorem in website/proofs
[ ! -d website/cards ] || cp -R website/cards "$out/"
python3 website/gifts.py "$out"

# A link to a file or a place in the page that isn't there fails the build. So does a text that still has to be filled in
for page in "$out"/*.html; do
  if grep -nE '@[A-Z]*@|NEW-THEOREM' "$page"; then echo "Not filled in: $page" >&2; exit 1; fi
  for link in $(grep -oE '(href|src)="[^"]+"' "$page" | cut -d'"' -f2 | sort -u); do
    case "$link" in
      https:*|mailto:*) ;;
      '#'*) grep -q "id=\"${link#?}\"" "$page" || { echo "No such place: $link" >&2; exit 1; } ;;
      *'#'*) grep -q "id=\"${link#*#}\"" "$out/${link%%#*}" || { echo "No such place: $link" >&2; exit 1; } ;;
      *) test -f "$out/$link" || { echo "No such file: $link" >&2; exit 1; } ;;
    esac
  done
done

# Cloudflare and browsers keep the styles and the script for hours. A new address for a changed one gets it at once
sum=$(cksum < "$out/style.css" | cut -d' ' -f1)
script=$(cksum < "$out/analytics.js" | cut -d' ' -f1)
gift_style=$(cksum < "$out/gift.css" | cut -d' ' -f1)
scenes=$(cksum < "$out/gift-scenes.js" | cut -d' ' -f1)
links=$(cksum < "$out/gift-link.js" | cut -d' ' -f1)
sed "s/gift-scenes.js'/gift-scenes.js?$scenes'/; s/gift-link.js'/gift-link.js?$links'/" website/gift.js > "$out/gift.js"
grep -q "gift-scenes.js?$scenes" "$out/gift.js" && grep -q "gift-link.js?$links" "$out/gift.js" || { echo "No import of gift-scenes.js or gift-link.js in gift.js" >&2; exit 1; }
gift_script=$(cksum < "$out/gift.js" | cut -d' ' -f1)
for page in "$out"/*.html; do
  sed "s/\"style.css\"/\"style.css?$sum\"/; s/\"analytics.js\"/\"analytics.js?$script\"/; s/\"gift.css\"/\"gift.css?$gift_style\"/; s/\"gift.js\"/\"gift.js?$gift_script\"/" "$page" > "$out/page.tmp"
  mv "$out/page.tmp" "$page"
  grep -q "analytics.js?$script" "$page" || { echo "No link to analytics.js in $page" >&2; exit 1; }
  grep -q "style.css?$sum" "$page" || { echo "No link to style.css in $page" >&2; exit 1; }
done
echo "The website is in $out"
