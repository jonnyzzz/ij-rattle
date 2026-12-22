#!/bin/bash
# Checks that the IDE and the license service agree about license keys. Needs Node.js, a JDK 25, and the sources from `build.sh sources`
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
platform="${RATCHET_IDE_WORK:-$here/../.work}/platform"
(cd "$platform" && RUN_WITHOUT_ULTIMATE_ROOT=true ./bazel.cmd build //rattle/customization:customization)
classes="$(find -L "$platform/out/bazel-bin/rattle/customization" -name 'customization.jar' | head -1)"
kotlin="$(find -L "$(cd "$platform" && RUN_WITHOUT_ULTIMATE_ROOT=true ./bazel.cmd info output_base 2>/dev/null)/external" -name 'kotlin-stdlib-[0-9]*.jar' ! -name '*sources*' | head -1)"
keys=(); while read -r line; do keys+=("$line"); done < <(node "$here/license_keys.mjs")
java -cp "$classes:$kotlin" "$here/LicenseTest.java" "${keys[@]}"
