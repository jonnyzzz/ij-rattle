#!/bin/bash
# Encrypts or decrypts files in place with the key in IDE_BUILD_KEY: see .github/workflows/ide.yml.
#
#   crypt.sh encrypt <file>…        <file> becomes <file>.enc
#   crypt.sh decrypt <file>.enc…    and back
set -euo pipefail
[ -n "${IDE_BUILD_KEY:-}" ] || { echo "The secret IDE_BUILD_KEY isn't set" >&2; exit 2; }
action="$1"
shift
for file in "$@"; do
  case "$action" in
    encrypt) openssl enc -aes-256-ctr -pbkdf2 -salt -pass env:IDE_BUILD_KEY -in "$file" -out "$file.enc" ;;
    decrypt) openssl enc -d -aes-256-ctr -pbkdf2 -pass env:IDE_BUILD_KEY -in "$file" -out "${file%.enc}" ;;
    *) exit 2 ;;
  esac
  rm "$file"
done
