#!/usr/bin/env bash
# Execute in the designated builder's Debian ARM64 cross-build root.
set -euo pipefail
SOURCE_ARCHIVE=${1:?pinned Mesa source archive required}
WORK=${2:?new absolute work directory required}
JOBS=${JOBS:-4}
XCB_ARCHIVE=${3:?pinned libxcb source archive required}
SCRIPT_DIR=$(cd -- "$(dirname -- "$0")" && pwd)
case "${ZINK_BUILD_VARIANT:-turnip}" in
    turnip) SOURCE_SHA=00cf67dfb00b2b070322ab515eeef07b1cd1175dbad491304a6ecf1055ac9b61; SOURCE_VERSION=27.0.0-devel ;;
    vortek) SOURCE_SHA=69712e5d76ca586c668ffdd55f1535ab45267454d66e911947fde4b027ea8bcf; SOURCE_VERSION=24.1.7 ;;
    *) exit 64 ;;
esac
case "$WORK" in /*) ;; *) exit 64 ;; esac
case "$JOBS" in 1|2|3|4) ;; *) exit 64 ;; esac
printf '%s  %s\n' "$SOURCE_SHA" "$SOURCE_ARCHIVE" | sha256sum -c -
[ ! -e "$WORK" ] || { echo 'refusing to reuse a build directory' >&2; exit 73; }
mkdir -p "$WORK/tmp" "$WORK/source"
tar -xzf "$SOURCE_ARCHIVE" -C "$WORK/source" --strip-components=1
SOURCE="$WORK/source"
[ "$(cat "$SOURCE/VERSION")" = "$SOURCE_VERSION" ] || exit 65
export TMPDIR="$WORK/tmp"
export SOURCE_DATE_EPOCH=1795900800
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
    --wrap-mode=nodownload --prefix=/opt/wine-zink --libdir=lib --buildtype=release \
    -Db_ndebug=true -Dstrip=true -Dplatforms=x11 -Dgallium-drivers=zink \
    -Dvulkan-drivers= -Dllvm=disabled -Dshared-llvm=disabled \
    -Dopengl=true -Dgles1=disabled -Dgles2=disabled -Degl=enabled -Dglx=dri \
    -Dgbm=enabled -Dglvnd=enabled -Dgallium-va=disabled -Dvideo-codecs= \
    -Dbuild-tests=false -Dtools= -Dvulkan-layers= -Dvalgrind=disabled -Dlibunwind=disabled \
    2>&1 | tee "$WORK/configure.log"
ninja -C "$WORK/build" -j"$JOBS" 2>&1 | tee "$WORK/ninja.log"
meson install -C "$WORK/build" --destdir "$WORK/stage" 2>&1 | tee "$WORK/install.log"
bash "$SCRIPT_DIR/build-wine-zink-xcb.sh" "$XCB_ARCHIVE" "$WORK" 2>&1 | tee "$WORK/native-xcb.log"
printf 'ZINK_BUILD_SUCCEEDED\n'
