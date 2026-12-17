#!/usr/bin/env bash
# Run inside an isolated Debian 13 build root on the designated Linux builder.
set -euo pipefail
SOURCE=${1:?fixed Mesa source required}
WORK=${2:?new absolute build directory required}
JOBS=${JOBS:-4}
case "$WORK" in /*) ;; *) exit 64 ;; esac
case "$JOBS" in 1|2|3|4) ;; *) exit 64 ;; esac
[ "$(cat "$SOURCE/VERSION")" = '27.0.0-devel' ] || exit 65
[ ! -e "$WORK" ] || { echo 'refusing to reuse a build directory' >&2; exit 73; }
mkdir -p "$WORK"/{tmp,output}
export TMPDIR="$WORK/tmp"
cat > "$WORK/aarch64.ini" <<'CROSS'
[binaries]
c = '/usr/bin/aarch64-linux-gnu-gcc'
cpp = '/usr/bin/aarch64-linux-gnu-g++'
ar = '/usr/bin/aarch64-linux-gnu-ar'
strip = '/usr/bin/aarch64-linux-gnu-strip'
pkg-config = '/usr/bin/pkg-config'
[host_machine]
system = 'linux'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'
[properties]
needs_exe_wrapper = true
pkg_config_libdir = ['/usr/lib/aarch64-linux-gnu/pkgconfig', '/usr/share/pkgconfig']
CROSS
meson setup "$WORK/build" "$SOURCE" --cross-file "$WORK/aarch64.ini" \
    --wrap-mode=nodownload --prefix=/usr --libdir=lib --buildtype=release \
    -Db_ndebug=true -Dstrip=true -Dplatforms=x11 -Dvulkan-drivers=freedreno \
    -Dfreedreno-kmds=kgsl -Dgallium-drivers= -Dllvm=disabled -Dshared-llvm=disabled \
    -Dopengl=false -Dgles1=disabled -Dgles2=disabled -Degl=disabled -Dglx=disabled \
    -Dgbm=disabled -Dglvnd=disabled -Dvideo-codecs= -Dbuild-tests=false \
    -Dtools= -Dvulkan-layers= -Dvalgrind=disabled -Dlibunwind=disabled \
    2>&1 | tee "$WORK/configure.log"
ninja -C "$WORK/build" -j"$JOBS" 2>&1 | tee "$WORK/ninja.log"
meson install -C "$WORK/build" --destdir "$WORK/stage" 2>&1 | tee "$WORK/install.log"
COMPONENT="$WORK/output/turnip-mesa-27.0.0-20261129-r1"
mkdir -p "$COMPONENT/lib"
cp "$WORK/stage/usr/lib/libvulkan_freedreno.so" "$COMPONENT/lib/"
python3 - "$WORK/stage/usr/share/vulkan/icd.d" "$COMPONENT/lib/vulkan-api-version" <<'PY'
import json, pathlib, re, sys
icds = list(pathlib.Path(sys.argv[1]).glob('freedreno_icd*.json'))
assert len(icds) == 1, icds
version = json.loads(icds[0].read_text())['ICD']['api_version']
assert re.fullmatch(r'1\.[0-4]\.[0-9]{1,5}', version), version
pathlib.Path(sys.argv[2]).write_text(version + '\n')
PY
cp "$SOURCE/docs/license.rst" "$COMPONENT/LICENSE.rst"
printf 'source=https://github.com/lfdevs/mesa-for-android-container\ncommit=406c855703729224ee9eb2cbe9334f687167f99d\nversion=27.0.0-devel\nlibc=glibc\narchitecture=aarch64\nbackend=kgsl\n' > "$COMPONENT/build.properties"
readelf -h "$COMPONENT/lib/libvulkan_freedreno.so" > "$WORK/elf-header.txt"
readelf -d "$COMPONENT/lib/libvulkan_freedreno.so" > "$WORK/elf-dynamic.txt"
readelf --version-info "$COMPONENT/lib/libvulkan_freedreno.so" > "$WORK/elf-versions.txt"
grep -q 'AArch64' "$WORK/elf-header.txt"
grep -q 'libc.so.6' "$WORK/elf-dynamic.txt"
if grep -E 'RPATH|RUNPATH|Shared library: \[(libc\.so|libandroid\.so|liblog\.so)\]' "$WORK/elf-dynamic.txt"; then
    echo 'incompatible dependency or embedded search path' >&2; exit 66
fi
tar -C "$COMPONENT" -cJf "$WORK/output/custom-turnip-mesa-27.0.0-20261129-r1.tar.xz" .
CATALOG="$WORK/output/catalog/glibc/opt/libs/mesa"
mkdir -p "$CATALOG"
(
    cd "$COMPONENT"
    7z a -t7z -m0=lzma2 "$CATALOG/turnip-mesa-27.0.0-20261129-r1.7z" lib LICENSE.rst build.properties
)
tar -C "$WORK/output/catalog" -cJf "$WORK/output/native-turnip-mesa-27.0.0-20261129-r1.tar.xz" glibc
sha256sum "$WORK/output/"*.tar.xz > "$WORK/output/SHA256SUMS"
printf 'TURNIP_BUILD_SUCCEEDED\n'
