#!/bin/sh
set -eu
output=${1:?new output directory required}
[ ! -e "$output" ] || { echo 'output already exists' >&2; exit 1; }
mkdir -p "$output"
source_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
for arch in i686 x86_64; do
    "$arch-w64-mingw32-gcc" -std=c11 -Os -Wall -Wextra -Werror \
        "$source_dir/wgl-probe.c" -o "$output/wgl-$arch.exe" -lopengl32 -lgdi32 -luser32
    "$arch-w64-mingw32-gcc" -std=c11 -Os -Wall -Wextra -Werror \
        "$source_dir/wined3d-probe.c" -o "$output/wined3d-$arch.exe" -ld3d9 -lgdi32 -luser32
done
