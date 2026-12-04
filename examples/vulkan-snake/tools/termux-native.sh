#!/data/data/com.termux/files/usr/bin/bash
set -eu
cd "$(dirname "$0")/.."
output="$1"
test "$(uname -m)" = aarch64 || { echo 'The acceptance project currently targets arm64-v8a.'; exit 1; }
test -x "$PREFIX/bin/clang++" || { echo 'Prepare native tools: install clang.'; exit 1; }
mkdir -p "$output/termux-native" "$output/termux-jni/arm64-v8a"
clang -std=c11 -O2 -fPIC -Wall -Wextra -c app/src/main/cpp/snake.c -o "$output/termux-native/snake.o"
clang++ -std=c++17 -O2 -fPIC -fno-exceptions -fno-rtti -Wall -Wextra -DVK_USE_PLATFORM_ANDROID_KHR -DSNAKE_BUILD_HOST='"Termux"' \
  -Iapp/src/main/cpp/vendor -c app/src/main/cpp/vulkan_renderer.cpp -o "$output/termux-native/renderer.o"
# The prefix loader has SONAME libvulkan.so.1 and is unsuitable for an APK. Link Android's public loader.
clang++ -shared -nostdlib++ -Wl,--no-undefined -Wl,-soname,libsnake.so \
  "$output/termux-native/snake.o" "$output/termux-native/renderer.o" \
  /system/lib64/libvulkan.so -landroid -llog -lm -o "$output/termux-jni/arm64-v8a/libsnake.so"
llvm-readelf -d "$output/termux-jni/arm64-v8a/libsnake.so"
if llvm-readelf -d "$output/termux-jni/arm64-v8a/libsnake.so" | grep 'NEEDED' | grep -E 'libvulkan.so.1|libc\+\+|libtermux'; then
  echo 'Unexpected private runtime dependency'; exit 1
fi
