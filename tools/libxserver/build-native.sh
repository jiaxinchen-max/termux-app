#!/bin/bash
set -euo pipefail
TASK_ROOT=${TASK_ROOT:-/workspace/libxserver-feature-parity}
PREFIX=/data/data/com.termux/files/usr
NDK_BIN=${NDK_BIN:-/home/builder/lib/android-ndk-r30/toolchains/llvm/prebuilt/linux-x86_64/bin}
export PATH="$NDK_BIN:/home/builder/.termux-build/_cache/android-r30-api-26-v0-upper/bin:$PATH"
export https_proxy=http://172.17.0.1:7897 http_proxy=http://172.17.0.1:7897 all_proxy=socks5://172.17.0.1:7897
STAGE="$TASK_ROOT/stage$PREFIX"
mkdir -p "$TASK_ROOT/build-render" "$TASK_ROOT/build-xserver" "$STAGE" "$TASK_ROOT/output"
cmake -S "$TASK_ROOT/src/cpp" -B "$TASK_ROOT/build-render" -DCMAKE_SYSTEM_NAME=Linux -DCMAKE_C_COMPILER="$NDK_BIN/aarch64-linux-android26-clang" -DCMAKE_CXX_COMPILER="$NDK_BIN/aarch64-linux-android26-clang++" -DCMAKE_BUILD_TYPE=MinSizeRel -DCMAKE_INSTALL_PREFIX="$PREFIX" -DCMAKE_BUILD_WITH_INSTALL_RPATH=ON -DCMAKE_INSTALL_RPATH="$PREFIX/lib" -DCMAKE_EXE_LINKER_FLAGS=-static-libstdc++ -DTERMUX_RENDER_FD_ONLY=OFF -DINSTALL_ASSETS=default
cmake --build "$TASK_ROOT/build-render" --target termux-render termux-render-sample termux-render-sample-cpp -j4
mkdir -p "$STAGE/lib/pkgconfig" "$STAGE/include/termux/render"
cp "$TASK_ROOT/build-render/libtermux-render.so" "$STAGE/lib/"
cp "$TASK_ROOT/src/cpp/include/"*.h "$STAGE/include/termux/render/"
cp "$TASK_ROOT/build-render/termux-render.pc" "$STAGE/lib/pkgconfig/"
cd "$TASK_ROOT/src/xserver"
autoreconf -fi
cd "$TASK_ROOT/build-xserver"
export CC="$NDK_BIN/aarch64-linux-android26-clang" CXX="$NDK_BIN/aarch64-linux-android26-clang++"
export AR=llvm-ar RANLIB=llvm-ranlib STRIP=llvm-strip
export CFLAGS="-fstack-protector-strong -Oz -fcommon -fPIC -DFNDELAY=O_NDELAY -Wno-int-to-pointer-cast"
export CPPFLAGS="-I$STAGE/include -isystem$PREFIX/include -I$PREFIX/include/libdrm"
export LDFLAGS="-L$STAGE/lib -L$PREFIX/lib -Wl,-rpath=$PREFIX/lib -Wl,--enable-new-dtags -Wl,--as-needed -Wl,-z,relro,-z,now"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig:$PREFIX/share/pkgconfig" PKG_CONFIG_PATH="$STAGE/lib/pkgconfig"
export PKG_CONFIG=/home/builder/.termux-build/_cache/android-r30-api-26-v0-upper/bin/pkg-config
"$TASK_ROOT/src/xserver/configure" --prefix="$PREFIX" --host=aarch64-linux-android --disable-dependency-tracking --disable-xorg --disable-xvfb --disable-xnest --disable-xwin --disable-kdrive --disable-xephyr --enable-lorie --enable-glamor --enable-glx --disable-dri --disable-dri2 --enable-dri3 --enable-present --disable-libunwind --enable-xshmfence --with-sha1=libcrypto --with-xkb-path="$PREFIX/share/X11/xkb" LIBS=-landroid-shmem ac_cv_path_RAWCPP=/usr/bin/cpp
make -j4
cp hw/lorie/Xlorie "$TASK_ROOT/output/"
printf '\nBUILD_NATIVE_OK\n'
