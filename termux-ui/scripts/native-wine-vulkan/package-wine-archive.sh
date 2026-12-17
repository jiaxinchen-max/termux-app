#!/usr/bin/env bash
# Build-time input only: never pass a user prefix or an untrusted source tree.
set -euo pipefail
SOURCE=${1:?source directory required}
OUTPUT=${2:?output archive required}
MEMBER=${3:?archive member required}
shift 3
# Following catalog symlinks can make tar emit hardlinks for Wine tool aliases.
# Android SELinux may deny link(2), so store each alias as an ordinary file.
tar --hard-dereference "$@" -C "$SOURCE" -cJf "$OUTPUT" "$MEMBER"
