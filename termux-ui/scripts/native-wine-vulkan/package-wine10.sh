#!/usr/bin/env bash
# Also usable to resume validation/packaging of a completed build without recompiling it.
set -euo pipefail
SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
WORK=${1:?completed isolated Wine build required}
case "$WORK" in /*) ;; *) exit 64 ;; esac
RUNTIME="$WORK/stage/data/data/com.termux/files/usr/glibc"
grep -Eq '^#define SONAME_LIBVULKAN "libvulkan\.so\.1"$' "$WORK/build/include/config.h"
for arch in i386 x86_64; do
    [ -s "$RUNTIME/lib/wine/$arch-windows/winevulkan.dll" ]
    [ -s "$RUNTIME/lib/wine/$arch-windows/vulkan-1.dll" ]
done
for module in winex11 winevulkan; do
    [ -s "$RUNTIME/lib/wine/x86_64-unix/$module.so" ]
done
if strings "$RUNTIME/lib/wine/x86_64-unix/winex11.so" | grep -F 'Wine was built without Vulkan support.' >/dev/null; then
    echo 'refusing to package the no-Vulkan X11 stub' >&2; exit 68
fi
readelf -h "$RUNTIME/bin/wine" | grep -q 'Advanced Micro Devices X86-64'
readelf -d "$RUNTIME/lib/wine/x86_64-unix/winex11.so" > "$WORK/winex11-needed.txt"
nm -S --defined-only "$RUNTIME/lib/wine/x86_64-unix/winex11.so" > "$WORK/winex11-symbols.txt"
read -r address size < <(awk '$4 == "X11DRV_VulkanInit" {print "0x" $1, "0x" $2}' "$WORK/winex11-symbols.txt")
[[ "$address" =~ ^0x[0-9a-fA-F]+$ && "$size" =~ ^0x[0-9a-fA-F]+$ ]]
# Ubuntu 18.04 objdump does not support --disassemble=<symbol>.
objdump -d --start-address="$address" --stop-address="$((address + size))" \
    "$RUNTIME/lib/wine/x86_64-unix/winex11.so" > "$WORK/winex11-vulkan-disassembly.txt"
COMPONENT="$WORK/output/wine-10.0-vulkan-r1"
[ ! -e "$COMPONENT" ] || { echo 'candidate already exists' >&2; exit 73; }
cp -a "$RUNTIME" "$COMPONENT"
if [ ! -e "$COMPONENT/bin/wine" ]; then cp "$COMPONENT/bin/wine64" "$COMPONENT/bin/wine"; fi
# Keep PE files byte-for-byte: GNU strip rewrites their DOS stub and destroys Wine's
# builtin marker, causing c0000135 even though the PE architecture still looks correct.
find "$COMPONENT/bin" "$COMPONENT/lib" -type f \( -name '*.so' -o -name wine -o -name wine64 -o -name wineserver \) \
    -exec strip --strip-debug {} +
python3 - "$RUNTIME" "$COMPONENT" <<'PY'
import pathlib, struct, sys
source, candidate = map(pathlib.Path, sys.argv[1:])
for arch, machine in (('i386', 0x14c), ('x86_64', 0x8664)):
    directory = 'lib/wine/' + arch + '-windows'
    for name in ('ntdll.dll', 'wineboot.exe', 'winevulkan.dll', 'vulkan-1.dll'):
        original = (source / directory / name).read_bytes()
        data = (candidate / directory / name).read_bytes()
        assert data == original, 'PE bytes changed during packaging: ' + name
        assert data[64:81] == b'Wine builtin DLL\0', 'missing builtin marker: ' + name
        pe = struct.unpack_from('<I', data, 60)[0]
        assert data[pe:pe+4] == b'PE\0\0' and struct.unpack_from('<H', data, pe+4)[0] == machine
print('PE_BUILTIN_MARKERS_AND_ARCHITECTURES_VALID')
PY
cp "$WORK/source/COPYING.LIB" "$COMPONENT/LICENSE"
cp "$WORK/source-sha256.txt" "$COMPONENT/source-sha256.txt"
printf 'version=10.0\nrevision=vulkan-r1\nlibc=glibc\nunix_arch=x86_64\nwindows_archs=i386,x86_64\nvulkan_soname=libvulkan.so.1\n' > "$COMPONENT/build.properties"
bash "$SCRIPT_DIR/package-wine-archive.sh" "$WORK/output" "$WORK/output/wine-10.0-vulkan-r1.tar.xz" wine-10.0-vulkan-r1
mkdir -p "$WORK/output/catalog/glibc"
ln -s ../../wine-10.0-vulkan-r1 "$WORK/output/catalog/glibc/glibc_wine_10.0"
bash "$SCRIPT_DIR/package-wine-archive.sh" "$WORK/output/catalog" "$WORK/output/glibc-wine-10.0-vulkan-r1.tar.xz" glibc --dereference
sha256sum "$WORK/output/"*.tar.xz > "$WORK/output/SHA256SUMS"
printf 'WINE_VULKAN_BUILD_SUCCEEDED\n'
