#!/bin/bash
# Builds Ratchet IDE from source. See README.md.
#
#   ide/build.sh sources         gets the pinned sources and puts our product into them
#   ide/build.sh plugins         builds our plugin and the Bazel plugin
#   ide/build.sh dist [-D…]      builds the downloads, with options for the platform's build
#   ide/build.sh all [-D…]       all of them
#
# RATCHET_IDE_WORK is the folder for the sources and the results, ide/.work by default. It needs about 60 GB.
# RATTLE_VERSION is the version of the IDE and of our plugin in it, such as 1.143. It is 1.0 by default.
# RATTLE_PLUGIN_ZIP is a built plugin to take, of that version. Without it, the plugin is built from this repository.
set -euo pipefail
# Bazel's Android rules fail if these lead to an SDK without content, as on GitHub's computers after "Make room". We build nothing for Android
unset ANDROID_HOME ANDROID_SDK_ROOT ANDROID_NDK ANDROID_NDK_HOME ANDROID_NDK_ROOT

ide="$(cd "$(dirname "$0")" && pwd)"
repo="$(dirname "$ide")"
work="${RATCHET_IDE_WORK:-$ide/.work}"
platform="$work/platform"
bazel_plugin="$work/bazel-plugin"
overlay="$platform/rattle"

property() { sed -n "s/^$1=//p" "$ide/versions.properties"; }
# The build number is the platform's, so that plugins see which platform it is. Our version comes after it, only in the
# application info, as in Android Studio: RCH-263.9005.84.1.143. See RatchetIdeProperties
version="${RATTLE_VERSION:-1.0}"
[[ "$version" =~ ^[0-9]+\.[0-9]+$ ]] || { echo "RATTLE_VERSION has to be like 1.143, and not $version" >&2; exit 2; }

# Gets one commit of a repository, without its history
checkout() {
  local name="$1" folder="$2" commit
  commit="$(property "$name.commit")"
  if [ "$(git -C "$folder" rev-parse HEAD 2>/dev/null || true)" != "$commit" ] || [ ! -e "$folder/.git" ]; then
    mkdir -p "$folder"
    [ -e "$folder/.git" ] || git -C "$folder" init -q
    git -C "$folder" fetch -q --depth 1 "$(property "$name.repository")" "$commit"
    git -C "$folder" checkout -q --force "$commit"
  fi
  # Without what an earlier run has changed
  git -C "$folder" reset -q --hard
  echo "$name: $commit"
}

# Our changes to other people's source are the patches in ide/patches, and nothing else
# Runs a command again if it fails, for servers that refuse a download for a while
again() {
  local wait
  for wait in 30 90; do
    "$@" && return
    echo "Failed. Trying again in $wait seconds: $*" >&2
    sleep "$wait"
  done
  "$@"
}

patches() {
  local folder="$1" patch
  for patch in "$ide/patches/$2"/*.patch; do
    git -C "$folder" apply --whitespace=nowarn "$patch" || { echo "$patch doesn't fit the pinned commit any more" >&2; exit 1; }
    echo "patched: $(basename "$patch")"
  done
}

sources() {
  checkout platform "$platform"
  checkout android "$platform/android"
  checkout bazel "$bazel_plugin"

  rm -rf "$bazel_plugin/platform-sdk" "$bazel_plugin/open_source_only.cfg"
  patches "$platform" platform
  patches "$bazel_plugin" bazel-plugin
  python3 "$ide/sources.py" "$platform"

  # Our product becomes a part of the platform's project
  mkdir -p "$overlay"
  rm -rf "$overlay/customization" "$overlay/installers" "$overlay/sdk" "$overlay/images" "$overlay/legal"
  cp -R "$ide/product/customization" "$ide/product/installers" "$ide/product/sdk" "$ide/legal" "$overlay/"
  cp -R "$ide/images/generated" "$overlay/images"
  mv "$overlay"/images/resources/* "$overlay/customization/resources/" && rmdir "$overlay/images/resources"
  cp "$ide"/images/*.svg "$overlay/customization/resources/"
  python3 "$ide/chromium_credits.py" "$platform" "$overlay/legal/chromium-credits.html"
}

plugins() {
  rm -rf "$overlay/plugins"
  mkdir -p "$overlay/plugins"
  local ours="${RATTLE_PLUGIN_ZIP:-}"
  if [ -z "$ours" ]; then
    (cd "$repo" && ./gradlew --console=plain buildPlugin "-PpluginVersion=$version")
    ours="$repo/build/distributions/ij-rattle-$version.zip"
  fi
  unzip -q "$ours" -d "$overlay/plugins"
  # What the Bazel plugin is compiled against, from the source of the platform
  (cd "$platform" && RUN_WITHOUT_ULTIMATE_ROOT=true again ./bazel.cmd build //rattle/sdk:sdk_deploy.jar)
  cp -f "$platform/out/bazel-bin/rattle/sdk/sdk_deploy.jar" "$bazel_plugin/platform-sdk/sdk.jar"
  # The plugin's build only takes the build number from it, and knows the platform by the product code IU
  echo "{\"productCode\": \"IU\", \"buildNumber\": \"$(property platform.build)\"}" > "$bazel_plugin/platform-sdk/product-info.json"
  # Its MODULE.bazel still names JetBrains' proprietary IDEs and plugins, as in go_2026_3 and go. None may be an input of what we build
  local inputs
  inputs="$(cd "$bazel_plugin" && again "$platform/bazel.cmd" query 'deps(//:plugin-bazel_zip)' --output=package)"
  if grep -E '^@.*_20[0-9]{2}_[0-9]|^@(.*[+])?(devkit|python|go|protoedit)/' <<< "$inputs"; then
    echo "The Bazel plugin would be built with the proprietary parts above" >&2
    exit 1
  fi
  # The launcher of the platform gets the version of Bazel that the plugin's sources ask for
  (cd "$bazel_plugin" && again "$platform/bazel.cmd" build //:plugin-bazel_zip)
  # Its .bazelrc puts Bazel's links into the folder out
  python3 "$ide/unpack_bazel_plugin.py" "$bazel_plugin/out/bazel-bin/plugin-bazel.zip" "$overlay/plugins" "$(property platform.build)"
  ls "$overlay/plugins"
}

dist() {
  local flags=("--jvm_flag=-Dbuild.number=$(property platform.build)" "--jvm_flag=-Drattle.version=$version" "--jvm_flag=-Dintellij.build.output.root=$work/out")
  for option in "$@"; do flags+=("--jvm_flag=$option"); done
  # The license texts come from the JARs that this step downloads
  (cd "$platform" && RUN_WITHOUT_ULTIMATE_ROOT=true again ./bazel.cmd build //rattle/installers:ratchet_ide)
  python3 "$ide/licenses.py" "$(cd "$platform" && RUN_WITHOUT_ULTIMATE_ROOT=true ./bazel.cmd info output_base)/external" "$overlay/legal"
  (cd "$platform" && RUN_WITHOUT_ULTIMATE_ROOT=true ./bazel.cmd run //rattle/installers:ratchet_ide -- "${flags[@]}")
  python3 "$ide/spdx.py" "$work/out/artifacts" "$platform"
  ls -l "$work/out/artifacts"
}

command="${1:-all}"
[ $# -eq 0 ] || shift
case "$command" in
  sources) sources ;;
  plugins) plugins ;;
  dist) dist "$@" ;;
  all) sources; plugins; dist "$@" ;;
  *) sed -n '2,10p' "$0"; exit 2 ;;
esac
