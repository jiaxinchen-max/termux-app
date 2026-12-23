#!/bin/bash
# Links the actual production renderer object, not a copied capability function.
# Build Xlorie first. Push renderer-capabilities-test to an Android device to run.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
: "${ANDROID_NDK_HOME:?}"
: "${RENDERER_OBJECT:?Set to the arm64 production lorie/renderer.c.o}"
: "${RENDERER_TEST_OUT:?Set outside the repository}"
mkdir -p "$RENDERER_TEST_OUT"
WRAPPED=(eglGetDisplay eglInitialize eglBindAPI AHardwareBuffer_allocate AHardwareBuffer_release
 AHardwareBuffer_describe AHardwareBuffer_lock AHardwareBuffer_unlock eglGetNativeClientBufferANDROID
 eglCreateImageKHR eglDestroyImageKHR eglChooseConfig eglCreateContext eglDestroyContext
 eglCreatePbufferSurface eglDestroySurface eglMakeCurrent glGenTextures glDeleteTextures
 glEGLImageTargetTexture2DOES glGenFramebuffers glDeleteFramebuffers glCheckFramebufferStatus
 glGetError glReadPixels)
ARGS=()
for symbol in "${WRAPPED[@]}"; do ARGS+=("-Wl,--wrap=$symbol"); done
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang" \
 -std=gnu11 -O0 -g -ffunction-sections -fdata-sections -Wl,--gc-sections "${ARGS[@]}" \
 "$ROOT/termux-x11/tools/renderer/tests/capabilities_test.c" "$RENDERER_OBJECT" \
 -landroid -lEGL -lGLESv2 -llog -o "$RENDERER_TEST_OUT/renderer-capabilities-test"
