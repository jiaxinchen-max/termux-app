#!/bin/bash
# Host: use JDK headers + declarations for Android-only types, then run a real ICD.
# Android: set ANDROID_NDK_HOME and pass 'android'; push/run the resulting binary separately.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
OUT=${VORTEK_TEST_OUT:?Set VORTEK_TEST_OUT outside the repository}
mkdir -p "$OUT"
cd "$ROOT"
GLSLANG=${GLSLANG:-glslangValidator}
"$GLSLANG" -V --target-env vulkan1.1 --vn state_vertex_spv termux-x11/tools/vortek/tests/state.vert -o "$OUT/state_vertex.h"
"$GLSLANG" -V --target-env vulkan1.1 --vn state_fragment_spv termux-x11/tools/vortek/tests/state.frag -o "$OUT/state_fragment.h"
ARGS=(-std=gnu11 -O0 -ffunction-sections -fdata-sections -Wl,--gc-sections -DVT_SERVER -DVK_NO_PROTOTYPES -DVK_USE_PLATFORM_ANDROID_KHR
 -I"$OUT"
 -Itermux-x11/src/main/cpp/third_party/vortek/vortekrenderer/include
 -Itermux-x11/src/main/cpp/third_party/vortek/winlator/include
 termux-x11/tools/vortek/tests/decoder_vulkan_test.c
 termux-x11/src/main/cpp/third_party/vortek/vortekrenderer/src/bc_codec.c
 termux-x11/src/main/cpp/third_party/vortek/vortekrenderer/src/request_handler.c
 termux-x11/src/main/cpp/third_party/vortek/vortekrenderer/src/vk_object.c
 termux-x11/src/main/cpp/third_party/vortek/winlator/src/arrays.c -ldl)
if [ "${1:-host}" = android ]; then
 : "${ANDROID_NDK_HOME:?}"
 "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang" "${ARGS[@]}" -llog -o "$OUT/decoder-android"
else
 : "${JAVA_HOME:?}"
 mkdir -p "$OUT/host-stubs/android"
 printf 'typedef struct AHardwareBuffer AHardwareBuffer;\n' > "$OUT/host-stubs/android/hardware_buffer.h"
 printf '\n' > "$OUT/host-stubs/android/log.h"
 cc "${ARGS[@]}" -lpthread -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" -I"$OUT/host-stubs" -o "$OUT/decoder-host"
 "$OUT/decoder-host"
fi
