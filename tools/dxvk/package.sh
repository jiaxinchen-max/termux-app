#!/usr/bin/env bash
# Current native contract: outer tar -> GLIBC opt archive -> per-component DLLs.
set -euo pipefail
FIXED=${1:?fixed DLL directory required}
OUTPUT=${2:?new absolute output archive required}
case "$FIXED:$OUTPUT" in /*:/*) ;; *) exit 64 ;; esac
test ! -e "$OUTPUT"
command -v 7z >/dev/null
STAGE=$(mktemp -d "$(dirname "$OUTPUT")/.dxvk-package.XXXXXX")
trap 'rm -rf -- "$STAGE"' EXIT
mkdir -p "$STAGE/payload/system32" "$STAGE/payload/syswow64" \
 "$STAGE/bundle/glibc/opt/libs/d3d"
for DLL in d3d10 d3d10_1 d3d10core d3d11 d3d9 dxgi; do
 cp "$FIXED/x64/$DLL.dll" "$STAGE/payload/system32/"
 cp "$FIXED/x32/$DLL.dll" "$STAGE/payload/syswow64/"
done
cp "$FIXED/LICENSE" "$FIXED/source-provenance.json" "$FIXED/toolchain-versions.txt" "$STAGE/payload/"
(cd "$STAGE/payload" && sha256sum system32/*.dll syswow64/*.dll LICENSE source-provenance.json toolchain-versions.txt > SHA256SUMS)
(cd "$STAGE/payload" && 7z a -t7z -mx=9 -mtc=off -mta=off -mtm=off \
 "$STAGE/bundle/glibc/opt/libs/d3d/dxvk-async-1.10.3.7z" \
 system32 syswow64 LICENSE source-provenance.json toolchain-versions.txt SHA256SUMS >/dev/null)
cp "$STAGE/payload/LICENSE" "$STAGE/payload/source-provenance.json" "$STAGE/payload/toolchain-versions.txt" "$STAGE/bundle/"
(cd "$STAGE/bundle" && sha256sum glibc/opt/libs/d3d/dxvk-async-1.10.3.7z LICENSE source-provenance.json toolchain-versions.txt > SHA256SUMS)
tar --sort=name --mtime='2026-12-23 00:00:00Z' --owner=0 --group=0 --numeric-owner \
 -C "$STAGE/bundle" -cJf "$OUTPUT" .
sha256sum "$OUTPUT"
