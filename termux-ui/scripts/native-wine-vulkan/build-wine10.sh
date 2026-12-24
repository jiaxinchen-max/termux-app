#!/usr/bin/env bash
# Build the existing, prepared Wine 10.0 source in a fresh directory on the Linux builder.
set -euo pipefail
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
SOURCE=${1:?prepared Wine source required}
WORK=${2:?new absolute build directory required}
JOBS=${JOBS:-4}
case "$WORK" in /*) ;; *) echo 'build directory must be absolute' >&2; exit 64 ;; esac
case "$JOBS" in 1|2|3|4) ;; *) echo 'JOBS must be between 1 and 4' >&2; exit 64 ;; esac
[ "$(cat "$SOURCE/VERSION")" = 'Wine version 10.0' ] || exit 65
[ ! -e "$WORK" ] || { echo 'refusing to reuse a build directory' >&2; exit 73; }
: "${WINE_PE_STRIP:?absolute path to LLVM strip required}"
case "$WINE_PE_STRIP" in /*) ;; *) echo 'LLVM strip path must be absolute' >&2; exit 64 ;; esac
[ -x "$WINE_PE_STRIP" ] || { echo 'LLVM strip is not executable' >&2; exit 64; }
PE_STRIP_VERSION=$("$WINE_PE_STRIP" --version)
case "$PE_STRIP_VERSION" in *LLVM*) ;; *) echo 'LLVM strip required; refusing GNU strip for PE' >&2; exit 64 ;; esac
mkdir -p "$WORK"/{source,build,stage,tmp,output}
export TMPDIR="$WORK/tmp"
cp -a "$SOURCE/." "$WORK/source/"
(
    cd "$WORK/source"
    find . -type f -print0 | LC_ALL=C sort -z | xargs -0 sha256sum
) > "$WORK/source-sha256.txt"
export CFLAGS='-march=x86-64 -msse3 -mfpmath=sse -O2 -DMAP_FIXED_NOREPLACE=0x100000'
export CXXFLAGS="$CFLAGS"
export LDFLAGS='-Wl,-O1,--sort-common,--as-needed'
cd "$WORK/build"
# Explicitly require Vulkan: configure must fail instead of shipping the no-Vulkan stub.
# New WoW64 produces both Windows architectures with a single x86_64 Unix runtime.
"$WORK/source/configure" --enable-win64 --enable-archs=i386,x86_64 \
    --with-vulkan --without-oss --without-opencl --disable-winemenubuilder \
    --disable-tests --prefix=/data/data/com.termux/files/usr/glibc \
    2>&1 | tee "$WORK/configure.log"
grep -Eq '^#define SONAME_LIBVULKAN "libvulkan\.so\.1"$' include/config.h || {
    echo 'Wine Vulkan SONAME was not enabled' >&2; exit 66;
}
make -j"$JOBS" 2>&1 | tee "$WORK/make.log"
make install DESTDIR="$WORK/stage" 2>&1 | tee "$WORK/install.log"
bash "$SCRIPT_DIR/package-wine10.sh" "$WORK"
