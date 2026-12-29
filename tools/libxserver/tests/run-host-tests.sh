#!/bin/sh
set -eu
cd "$(dirname "$0")/../../.."
TEST_OUTPUT=$(mktemp -d)
trap 'rm -rf "$TEST_OUTPUT"' EXIT
TEST_JDK=${JAVA_HOME:-/home/user/.local/jdks/temurin-17}
cc -std=gnu11 -Wall -Wextra -Werror -pthread ${TEST_SANITIZERS:-} \
    tools/libxserver/tests/test_protocol.c termux-x11/src/main/cpp/lorie/event_channel.c -o "$TEST_OUTPUT/protocol"
"$TEST_OUTPUT/protocol"
cc -std=gnu11 -Wall -Wextra -Werror -pthread ${TEST_SANITIZERS:-} \
    -Itools/libxserver/tests/include -I"$TEST_JDK/include" -I"$TEST_JDK/include/linux" \
    tools/libxserver/tests/test_window_provider.c termux-x11/src/main/cpp/lorie/external_window_provider.c -o "$TEST_OUTPUT/window"
"$TEST_OUTPUT/window"
cc -std=gnu11 -DVT_SERVER -DVK_USE_PLATFORM_ANDROID_KHR -DVK_NO_PROTOTYPES \
    -ffunction-sections -fdata-sections -Wl,--gc-sections ${TEST_SANITIZERS:-} \
    -Itools/libxserver/tests/include -I"$TEST_JDK/include" -I"$TEST_JDK/include/linux" \
    -Itermux-x11/src/main/cpp/third_party/vortek/vortekrenderer/include \
    -Itermux-x11/src/main/cpp/third_party/vortek/winlator/include \
    tools/libxserver/tests/test_present_sync.c \
    termux-x11/src/main/cpp/third_party/vortek/vortekrenderer/src/xwindow_swapchain.c -o "$TEST_OUTPUT/sync"
"$TEST_OUTPUT/sync"

cc -std=gnu11 -Wall -Wextra -Werror ${TEST_SANITIZERS:-} \
    tools/libxserver/tests/test_perf.c -o "$TEST_OUTPUT/perf"
"$TEST_OUTPUT/perf"
