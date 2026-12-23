#!/bin/bash
# Run on the component compiler; APK/native app builds remain local.
set -euo pipefail
ABI=${1:-arm64-v8a}
OUTPUT=${2:?Usage: build-spirv-tools.sh ABI OUTPUT.tar.xz}
case "$ABI" in arm64-v8a|armeabi-v7a|x86|x86_64) ;; *) exit 2;; esac
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to NDK 25.1.8937393}"
grep -q 'Pkg.Revision = 25.1.8937393' "$ANDROID_NDK_HOME/source.properties"
TASK_ROOT=${VORTEK_BUILD_ROOT:-"$PWD/vortek-spirv-build"}
mkdir -p "$TASK_ROOT"
cd "$TASK_ROOT"
curl -fL --retry 3 https://codeload.github.com/leegao/SPIRV-Tools/tar.gz/20a5b4305f22d94f78281d7fd9a185ae89590d4f -o tools.tar.gz
curl -fL --retry 3 https://codeload.github.com/KhronosGroup/SPIRV-Headers/tar.gz/97e96f9e9defeb4bba3cfbd034dec516671dd7a3 -o headers.tar.gz
sha256sum -c <<'SUMS'
270ed269bb2373ac27b7c3522d98bd574e5cc599a2bcce44e937bb322ebe2788  tools.tar.gz
288835eee302fc60e6833cd04df22515bd3abaab7f209f1fbd9c287663075827  headers.tar.gz
SUMS
mkdir -p source source/external/spirv-headers
tar -xzf tools.tar.gz -C source --strip-components=1
tar -xzf headers.tar.gz -C source/external/spirv-headers --strip-components=1
cmake -S source -B "build-$ABI" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static \
  -DCMAKE_BUILD_TYPE=MinSizeRel -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
  -DSPIRV_SKIP_TESTS=ON -DSPIRV_SKIP_EXECUTABLES=ON -DSPIRV_WERROR=OFF \
  -DCMAKE_CXX_FLAGS='-ffunction-sections -fdata-sections -g0' \
  ${VORTEK_CMAKE_ARGS:-}
cmake --build "build-$ABI" --target SPIRV-Tools-opt -j "${VORTEK_BUILD_JOBS:-4}"
PACKAGE="$TASK_ROOT/package-$ABI"
mkdir -p "$PACKAGE/lib" "$PACKAGE/include"
cp "build-$ABI/source/opt/libSPIRV-Tools-opt.a" "build-$ABI/source/libSPIRV-Tools.a" "$PACKAGE/lib/"
cp -a source/include/spirv-tools "$PACKAGE/include/"
cp source/LICENSE "$PACKAGE/LICENSE"
tar -cJf "$OUTPUT" -C "$PACKAGE" .
sha256sum "$OUTPUT"
