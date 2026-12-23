#!/usr/bin/env bash
# Run on the component builder with MinGW and glslangValidator in PATH.
set -euo pipefail
RECIPE=$(cd -- "$(dirname -- "$0")" && pwd)
command -v 7z >/dev/null
WORK=${1:?new absolute build directory required}
JOBS=${JOBS:-4}
case "$JOBS" in 1|2|3|4|5|6|7|8) ;; *) exit 64 ;; esac
python3 "$RECIPE/prepare.py" "$WORK"
mkdir -p "$WORK/probes"
for target in x86_64 i686; do
 "$target-w64-mingw32-gcc" -Wall -Wextra -Werror -O2 -static \
  "$RECIPE/float-probe.c" -o "$WORK/probes/float-probe-$target.exe" -ld3d9 -lm
done
meson --version > "$WORK/toolchain-versions.txt"
glslangValidator --version >> "$WORK/toolchain-versions.txt"
for target in x86_64 i686; do
 "$target-w64-mingw32-g++" --version >> "$WORK/toolchain-versions.txt"
done
for phase in control fixed; do
 if [ "$phase" = fixed ]; then
  python3 - "$RECIPE" "$WORK" <<'PY'
import sys,json
from pathlib import Path
sys.path.insert(0,sys.argv[1]);import prepare
work=Path(sys.argv[2]);manifest=json.loads((work/'source-provenance.json').read_text())
prepare.apply_patch(work/'source',Path(sys.argv[1])/manifest['patches'][-1]['file'])
(work/'source/version.h.in').write_text('#pragma once\n#define DXVK_VERSION "v1.10.3-async-float-r1"\n')
manifest.update(profile_version='v1.10.3-async-float-r1',float_fix_applied=True)
(work/'source-provenance.json').write_text(json.dumps(manifest,indent=2)+'\n')
PY
 fi
 for spec in '64:x86_64:x64' '32:i686:x32'; do
  IFS=: read -r BITS TARGET OUTPUT <<< "$spec"
  if [ "$phase" = control ]; then
   meson setup "$WORK/build.$BITS" "$WORK/source" \
    --cross-file "$WORK/source/build-win$BITS.txt" --buildtype release \
    --strip --wrap-mode=nodownload --prefix "$WORK/install" \
    --bindir "$OUTPUT" --libdir "$OUTPUT"
  fi
  meson compile -C "$WORK/build.$BITS" -j "$JOBS"
  meson install -C "$WORK/build.$BITS" --no-rebuild
  mkdir -p "$WORK/$phase/$OUTPUT"
  cp "$WORK/install/$OUTPUT/"*.dll "$WORK/$phase/$OUTPUT/"
  "$TARGET-w64-mingw32-objdump" -f "$WORK/$phase/$OUTPUT/d3d9.dll" > "$WORK/$phase/pe$BITS.txt"
  if [ "$BITS" = 64 ]; then grep -q 'pei-x86-64' "$WORK/$phase/pe$BITS.txt";
  else grep -q 'pei-i386' "$WORK/$phase/pe$BITS.txt"; fi
 done
 cp "$WORK/source/LICENSE" "$WORK/source-provenance.json" "$WORK/toolchain-versions.txt" "$WORK/$phase/"
 (cd "$WORK/$phase" && sha256sum x32/*.dll x64/*.dll LICENSE source-provenance.json toolchain-versions.txt > SHA256SUMS)
 echo "DXVK_1103_BUILD_OK phase=$phase NOT_GAME_ACCEPTANCE"
done
bash "$RECIPE/package.sh" "$WORK/fixed" "$WORK/native-dxvk-async-1.10.3.tar.xz"
