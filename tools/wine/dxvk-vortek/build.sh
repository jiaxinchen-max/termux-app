#!/usr/bin/env bash
# Execute on the designated component builder, with pinned MinGW >= 10 in PATH.
set -euo pipefail
RECIPE=$(cd -- "$(dirname -- "$0")" && pwd)
WORK=${1:?new absolute component build directory required}
JOBS=${JOBS:-4}
case "$JOBS" in 1|2|3|4|5|6|7|8) ;; *) echo 'JOBS must be 1..8' >&2; exit 64 ;; esac
python3 "$RECIPE/prepare.py" "$WORK"
mkdir -p "$WORK/output"
meson --version > "$WORK/toolchain-versions.txt"
glslangValidator --version >> "$WORK/toolchain-versions.txt"
for spec in '64:x86_64:x64' '32:i686:x32'; do
    IFS=: read -r BITS TARGET OUTPUT <<< "$spec"
    "$TARGET-w64-mingw32-g++" --version >> "$WORK/toolchain-versions.txt"
    meson setup "$WORK/build.$BITS" "$WORK/source" \
        --cross-file "$WORK/source/build-win$BITS.txt" \
        --buildtype release --strip --wrap-mode=nodownload \
        --prefix "$WORK/output" --bindir "$OUTPUT" --libdir "$OUTPUT" \
        -Dtermux_vortek_d3d9=true -Denable_d3d9=true \
        -Denable_dxgi=false -Denable_d3d10=false -Denable_d3d11=false
    meson compile -C "$WORK/build.$BITS" -j "$JOBS"
    meson install -C "$WORK/build.$BITS" --no-rebuild
    rm -f "$WORK/output/$OUTPUT/d3d9.dll.a"
    test -s "$WORK/output/$OUTPUT/d3d9.dll"
    "$TARGET-w64-mingw32-objdump" -f "$WORK/output/$OUTPUT/d3d9.dll" > "$WORK/pe$BITS.txt"
    if [ "$BITS" = 64 ]; then grep -q 'pei-x86-64' "$WORK/pe$BITS.txt";
    else grep -q 'pei-i386' "$WORK/pe$BITS.txt"; fi
done
cp "$WORK/source/LICENSE" "$WORK/output/LICENSE"
cp "$WORK/source/subprojects/libdisplay-info/LICENSE" "$WORK/output/LICENSE.libdisplay-info"
cp "$WORK/source-provenance.json" "$WORK/toolchain-versions.txt" "$WORK/output/"
printf '%s\n' 'version=2.3.1-vortek-r1' 'scope=D3D9-only' \
    'qualification=experimental-unverified' 'noFeatureSpoofing=true' > "$WORK/output/build.properties"
(cd "$WORK/output" && sha256sum x32/d3d9.dll x64/d3d9.dll LICENSE LICENSE.libdisplay-info \
    source-provenance.json toolchain-versions.txt build.properties > SHA256SUMS)
tar --sort=name --mtime='2026-12-23 00:00:00Z' --owner=0 --group=0 --numeric-owner \
    -C "$WORK/output" -cJf "$WORK/dxvk-2.3.1-vortek-r1.tar.xz" .
sha256sum "$WORK/dxvk-2.3.1-vortek-r1.tar.xz"
echo DXVK_VORTEK_D3D9_BUILD_OK_NOT_GAME_ACCEPTANCE
