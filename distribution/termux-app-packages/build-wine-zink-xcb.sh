#!/usr/bin/env bash
# Companion build in the same Debian ARM64 cross sysroot as Mesa.
set -euo pipefail
ARCHIVE=${1:?pinned libxcb source archive required}
WORK=${2:?existing Mesa work directory required}
printf '%s  %s\n' 2c69287424c9e2128cb47ffe92171e10417041ec2963bceafb65cb3fcf8f0b85 "$ARCHIVE" | sha256sum -c -
[ -d "$WORK" ] && [ ! -e "$WORK/xcb-native-source" ] && [ ! -e "$WORK/xcb-native-build" ] || exit 73
mkdir "$WORK/xcb-native-source" "$WORK/xcb-native-build"
tar -xzf "$ARCHIVE" -C "$WORK/xcb-native-source" --strip-components=1
python3 - "$WORK/xcb-native-source/src/xcb_util.c" <<'PY'
from pathlib import Path
import sys
path = Path(sys.argv[1])
source = path.read_text()
old = '"/tmp/.X11-unix/X"'
assert source.count(old) == 1
path.write_text(source.replace(old, '"/data/data/com.termux/files/usr/tmp/.X11-unix/X"'))
PY
export SOURCE_DATE_EPOCH=1795900800
cd "$WORK/xcb-native-build"
PKG_CONFIG_LIBDIR=/usr/lib/aarch64-linux-gnu/pkgconfig:/usr/share/pkgconfig \
    ../xcb-native-source/configure --host=aarch64-linux-gnu --prefix=/opt/wine-zink-native-xcb \
    --enable-shared --disable-static --disable-devel-docs --without-doxygen --without-launchd \
    --enable-xinput --enable-xkb CFLAGS='-O2 -fPIC' LDFLAGS='-Wl,-z,relro,-z,now'
make -j4
make DESTDIR="$WORK/xcb-native-stage" install
printf 'NATIVE_XCB_BUILD_SUCCEEDED\n'
