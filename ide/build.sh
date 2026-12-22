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
  git -C "$folder" checkout -q --force .
  echo "$name: $commit"
}

sources() {
  checkout platform "$platform"
  checkout android "$platform/android"
  checkout bazel "$bazel_plugin"

  # The lock file of the Bazel plugin's sources may be behind their MODULE.bazel, which fails the build. This keeps the
  # locked versions with their checksums, and doesn't resolve them anew
  python3 - "$bazel_plugin/MODULE.bazel" <<'PATCH'
import pathlib, sys
file = pathlib.Path(sys.argv[1])
text, lock = file.read_text(), '    lock_file = "//:maven_install.json",\n'
if "fail_if_repin_required" not in text:
    assert text.count(lock) == 1, "MODULE.bazel has changed: see ide/build.sh"
    file.write_text(text.replace(lock, "    fail_if_repin_required = False,\n" + lock))
PATCH

  # What has no license doesn't get into the build
  python3 "$ide/without_unlicensed.py" "$platform"
  python3 "$ide/sources.py" "$platform"

  # Our product becomes a part of the platform's project
  mkdir -p "$overlay"
  rm -rf "$overlay/customization" "$overlay/installers" "$overlay/images" "$overlay/legal"
  cp -R "$ide/product/customization" "$ide/product/installers" "$ide/legal" "$overlay/"
  cp -R "$ide/images/generated" "$overlay/images"
  mv "$overlay"/images/resources/* "$overlay/customization/resources/" && rmdir "$overlay/images/resources"
  cp "$ide"/images/*.svg "$overlay/customization/resources/"
  python3 "$ide/register.py" "$platform/.idea/modules.xml" \
    rattle/customization/ratchet.ide.customization.iml rattle/installers/ratchet.ide.installers.iml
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
  # The launcher of the platform gets the version of Bazel that the plugin's sources ask for
  (cd "$bazel_plugin" && "$platform/bazel.cmd" build //:plugin-bazel_zip)
  # Its .bazelrc puts Bazel's links into the folder out
  python3 "$ide/unpack_bazel_plugin.py" "$bazel_plugin/out/bazel-bin/plugin-bazel.zip" "$overlay/plugins" "$(property platform.build)"
  ls "$overlay/plugins"
}

dist() {
  local flags=("--jvm_flag=-Dbuild.number=$(property platform.build)" "--jvm_flag=-Drattle.version=$version" "--jvm_flag=-Dintellij.build.output.root=$work/out")
  for option in "$@"; do flags+=("--jvm_flag=$option"); done
  # The license texts come from the JARs that this step downloads
  (cd "$platform" && RUN_WITHOUT_ULTIMATE_ROOT=true ./bazel.cmd build //rattle/installers:ratchet_ide)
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
