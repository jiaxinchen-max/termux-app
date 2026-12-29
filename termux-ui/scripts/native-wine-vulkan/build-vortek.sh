#!/usr/bin/env bash
# Run in the designated component builder's Debian cross-compilation root.
set -euo pipefail
SOURCE=${1:?pinned extracted source required}
WORK=${2:?new absolute build directory required}
PROBE_SOURCE=${3:?Vortek probe source required}
RECIPE=$(cd -- "$(dirname -- "$0")" && pwd)
case "$WORK" in /*) ;; *) exit 64 ;; esac
[ ! -e "$WORK" ] || { echo 'refusing to overwrite a build directory' >&2; exit 73; }
mkdir -p "$WORK/source" "$WORK/output"
cp -a "$SOURCE/." "$WORK/source/"
python3 "$RECIPE/patch-vortek-client.py" "$WORK/source"
cmake -S "$WORK/source" -B "$WORK/build" -DCMAKE_SYSTEM_NAME=Linux \
    -DCMAKE_SYSTEM_PROCESSOR=aarch64 -DCMAKE_C_COMPILER=aarch64-linux-gnu-gcc \
    -DCMAKE_BUILD_TYPE=Release -DCMAKE_C_FLAGS='-pthread -Wno-parentheses'
cmake --build "$WORK/build" -j4
PAYLOAD="$WORK/output/shared-vortek-client-r4"
mkdir -p "$PAYLOAD/lib" "$PAYLOAD/bin"
cp "$WORK/build/libvulkan_vortek.so" "$PAYLOAD/lib/"
aarch64-linux-gnu-strip --strip-unneeded "$PAYLOAD/lib/libvulkan_vortek.so"
aarch64-linux-gnu-gcc -O2 -Wall -Werror=implicit-function-declaration "$PROBE_SOURCE" -lvulkan -lX11 -lxcb -o "$PAYLOAD/bin/vortek-probe"
aarch64-linux-gnu-strip --strip-unneeded "$PAYLOAD/bin/vortek-probe"
cp "$SOURCE/LICENSE" "$PAYLOAD/LICENSE"
printf 'source=https://github.com/brunodev85/vortek\ncommit=b1730c5def9b575672e671aee11d79ae7adc63d1\nprotocol=termux-v1\nclientRevision=4\nloaderInterface=5\narchitecture=aarch64\nlibc=glibc\n' > "$PAYLOAD/build.properties"
readelf -h "$PAYLOAD/lib/libvulkan_vortek.so" > "$WORK/elf-header.txt"
readelf -d "$PAYLOAD/lib/libvulkan_vortek.so" > "$WORK/elf-dynamic.txt"
readelf --version-info "$PAYLOAD/lib/libvulkan_vortek.so" > "$WORK/elf-versions.txt"
grep -q 'AArch64' "$WORK/elf-header.txt"
grep -q 'libc.so.6' "$WORK/elf-dynamic.txt"
if grep -E 'RPATH|RUNPATH|Shared library: \[(libc\.so|libandroid\.so|liblog\.so)\]' "$WORK/elf-dynamic.txt"; then exit 66; fi
if strings "$PAYLOAD/lib/libvulkan_vortek.so" | grep -F '/data/data/com.winlator'; then exit 66; fi
(cd "$PAYLOAD" && sha256sum lib/libvulkan_vortek.so bin/vortek-probe build.properties LICENSE > SHA256SUMS)
tar --sort=name --mtime='2026-12-29 00:00:00Z' --owner=0 --group=0 --numeric-owner \
    -C "$PAYLOAD" -cJf "$WORK/output/shared-vortek-client-r4.tar.xz" .
sha256sum "$WORK/output/shared-vortek-client-r4.tar.xz"
echo VORTEK_CLIENT_BUILD_SUCCEEDED
