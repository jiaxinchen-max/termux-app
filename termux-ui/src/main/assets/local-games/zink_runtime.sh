#!/bin/sh
# The caller supplies a validated component root and runs probes in a child process.
# Never export LD_LIBRARY_PATH here: Android host services must remain Bionic processes.
# Fixed codes only; a task-private file carries failures across the Native child process.
graphics_known_failure() {
    case "$1" in
        zink_selection_required|zink_selection_invalid|zink_payload_invalid|zink_dependencies_missing|zink_binding_missing|zink_context_probe_failed|zink_hardware_renderer_mismatch|zink_client_version_mismatch|vortek_payload_invalid|vortek_dependencies_missing|vortek_broker_socket_missing|vortek_device_probe_failed|vortek_hardware_renderer_mismatch|vortek_xserver_unsupported|virgl_client_library_missing|virgl_client_dependencies_missing|virgl_socket_busy|virgl_session_busy|virgl_server_missing|virgl_server_exited|virgl_socket_timeout|virgl_context_probe_failed|virgl_renderer_mismatch|wine_configuration_prepare_required|wine_configuration_apply_failed) return 0 ;;
        *) return 1 ;;
    esac
}
graphics_record_failure() {
    graphics_known_failure "$1" || return 0
    [ -n "${GAMES_GRAPHICS_FAILURE_FILE:-}" ] || return 0
    [ ! -L "$GAMES_GRAPHICS_FAILURE_FILE" ] || return 0
    # The enclosing task owns this directory; first failure is the primary cause.
    [ -e "$GAMES_GRAPHICS_FAILURE_FILE" ] || printf '%s\n' "$1" > "$GAMES_GRAPHICS_FAILURE_FILE"
}
graphics_read_failure() {
    [ -f "$1" ] && [ ! -L "$1" ] && [ "$(wc -c < "$1")" -le 128 ] || return 1
    graphics_code=$(cat "$1") || return 1
    graphics_known_failure "$graphics_code" || return 1
    printf '%s' "$graphics_code"
}

zink_is_component() {
    case "$1" in mesa-zink-27.0.0-devel-20261129-r1|mesa-zink-vortek-24.1.7-20261228-r1) return 0 ;; *) return 1 ;; esac
}

zink_component_version() {
    case "$1" in
        mesa-zink-27.0.0-devel-20261129-r1) printf '%s' '27.0.0-devel' ;;
        mesa-zink-vortek-24.1.7-20261228-r1) printf '%s' '24.1.7' ;;
        *) return 1 ;;
    esac
}

zink_require_selection() {
    [ -n "$1" ] || { graphics_record_failure zink_selection_required; printf 'ERROR: zink_selection_required\n' >&2; return 1; }
    zink_is_component "$1" || { graphics_record_failure zink_selection_invalid; printf 'ERROR: zink_selection_invalid\n' >&2; return 1; }
}

zink_clear_environment() {
    unset GALLIUM_DRIVER MESA_LOADER_DRIVER_OVERRIDE LIBGL_ALWAYS_SOFTWARE BOX64_LIBGL
    unset LIBGL_DRIVERS_PATH GALLIUM_PIPE_SEARCH_DIR __GLX_VENDOR_LIBRARY_NAME
    unset __EGL_VENDOR_LIBRARY_FILENAMES LIBGL_KOPPER_DRI2 LIBGL_KOPPER_DISABLE VTEST_SOCKET_NAME
    unset MESA_DRIRC_CONFIGDIR VK_DRIVER_FILES VK_ICD_FILENAMES
    unset NATIVE_GL_LIBRARY_PATH ZINK_RUNTIME_ROOT ZINK_RUNTIME_TRANSLATOR ZINK_RUNTIME_COMPONENT_ID ZINK_RUNTIME_VERSION
    unset VORTEK_RUNTIME_ENABLED VORTEK_RUNTIME_HOST_ROOT VORTEK_RUNTIME_GUEST_ROOT VORTEK_RUNTIME_CLIENT_SOCKET
    ZINK_RUNTIME_ENABLED=0
}

zink_check_payload() {
    zk_root=$1
    zk_id=${2:-mesa-zink-27.0.0-devel-20261129-r1}
    zink_is_component "$zk_id" || return 1
    [ -d "$zk_root" ] && [ ! -L "$zk_root" ] &&
        [ -f "$zk_root/SHA256SUMS" ] && [ ! -L "$zk_root/SHA256SUMS" ] &&
        [ "$(wc -c < "$zk_root/SHA256SUMS")" -le 32768 ] || return 1
    if [ "$zk_id" = mesa-zink-27.0.0-devel-20261129-r1 ]; then
        [ -s "$zk_root/lib/libgallium-27.0.0-devel.so" ] && [ ! -L "$zk_root/lib/libgallium-27.0.0-devel.so" ] || return 1
    fi
    for zk_file in lib/libGL.so.1 lib/dri/zink_dri.so lib/libvulkan.so.1 \
            lib/libGLX_mesa.so.0 lib/libEGL_mesa.so.0 lib/libEGL.so.1 lib/libGLX.so.0 \
            lib/libOpenGL.so.0 lib/libGLdispatch.so.0 share/glvnd/egl_vendor.d/50_mesa.json native/lib/libxcb.so.1; do
        [ -s "$zk_root/$zk_file" ] && [ ! -L "$zk_root/$zk_file" ] || return 1
    done
    # Validate manifest paths before giving them to the checksum reader.
    while IFS= read -r zk_line; do
        printf '%s\n' "$zk_line" | LC_ALL=C grep -Eq '^[0-9a-f]{64}  (native/lib|lib|share)/[A-Za-z0-9/._+-]+$' || return 1
        zk_path=${zk_line#*  }
        case "$zk_path" in *..*|*//*) return 1 ;; esac
        [ ! -L "$zk_root/$zk_path" ] && [ -f "$zk_root/$zk_path" ] || return 1
    done < "$zk_root/SHA256SUMS"
    (cd "$zk_root" && sha256sum -c --quiet SHA256SUMS) || return 1
}

zink_activate() {
    zink_is_component "$1" || return 1
    ZINK_RUNTIME_ROOT=$2
    ZINK_RUNTIME_COMPONENT_ID=$1
    ZINK_RUNTIME_VERSION=$(zink_component_version "$1") || return 1
    case "${VORTEK_RUNTIME_ENABLED:-0}:$1" in
        1:mesa-zink-vortek-24.1.7-20261228-r1|0:mesa-zink-27.0.0-devel-20261129-r1) ;;
        *) graphics_record_failure zink_selection_invalid; printf 'ERROR: zink_selection_invalid\n' >&2; return 1 ;;
    esac
    case "$3" in box64|hangover) ;; *) return 1 ;; esac
    ZINK_RUNTIME_TRANSLATOR=$3
    ZINK_RUNTIME_ENABLED=1
    printf 'OpenGL Zink: component=%s translator=%s libGL=%s/lib/libGL.so.1 ICD=%s\n' \
        "$1" "$3" "$ZINK_RUNTIME_ROOT" "${VK_DRIVER_FILES:-}"
}

# Invoke only inside the Wine/probe child, never around host X11/audio services.
zink_client_environment() {
    [ "${ZINK_RUNTIME_ENABLED:-0}" = 1 ] || return 0
    export GALLIUM_DRIVER=zink MESA_LOADER_DRIVER_OVERRIDE=zink LIBGL_ALWAYS_SOFTWARE=0
    export LIBGL_DRIVERS_PATH="$ZINK_RUNTIME_ROOT/lib/dri"
    export GALLIUM_PIPE_SEARCH_DIR="$ZINK_RUNTIME_ROOT/lib"
    export MESA_DRIRC_CONFIGDIR="$ZINK_RUNTIME_ROOT/share/drirc.d"
    export __GLX_VENDOR_LIBRARY_NAME=mesa LIBGL_KOPPER_DRI2=true
    export __EGL_VENDOR_LIBRARY_FILENAMES="$ZINK_RUNTIME_ROOT/share/glvnd/egl_vendor.d/50_mesa.json"
    if [ "$ZINK_RUNTIME_COMPONENT_ID" = mesa-zink-vortek-24.1.7-20261228-r1 ]; then
        export ZINK_DESCRIPTORS=lazy
    fi
    case "$ZINK_RUNTIME_TRANSLATOR" in
        box64) export BOX64_LIBGL="$ZINK_RUNTIME_ROOT/lib/libGL.so.1" ;;
        hangover) unset BOX64_LIBGL ;;
    esac
}

zink_run_client() (
    zink_client_environment || exit 1
    if command -v vortek_client_environment >/dev/null 2>&1; then vortek_client_environment || exit 1; fi
    exec "$@"
)

# Callback must have a finite timeout and create an actual context with the selected loader/ICD.
zink_probe_renderer() (
    zk_log=$1; shift
    zk_probe=$(mktemp "$TERMUX_FILES_DIR/usr/tmp/.games-zink-probe.XXXXXXXX") || return 1
    trap 'rm -f "$zk_probe"' EXIT
    trap 'exit 129' HUP
    trap 'exit 130' INT
    trap 'exit 143' TERM
    trap 'exit 143' TERM
    trap 'exit 130' INT
    trap 'exit 129' HUP
    if ! "$@" > "$zk_probe" 2>&1; then
        cat "$zk_probe" >> "$zk_log"; rm -f "$zk_probe"
        graphics_record_failure zink_context_probe_failed; printf 'ERROR: zink_context_probe_failed; see %s\n' "$zk_log" >&2; return 1
    fi
    cat "$zk_probe" >> "$zk_log"
    if ! LC_ALL=C grep -Eq '^OpenGL renderer string: .+[^[:space:]]' "$zk_probe" ||
            ! LC_ALL=C grep -Eq '^OpenGL (core profile )?version string: [0-9]+\.[0-9]+' "$zk_probe"; then
        graphics_record_failure zink_context_probe_failed
        printf 'ERROR: zink_context_probe_failed; see %s\n' "$zk_log" >&2; return 1
    fi
    zk_gpu_pattern='OpenGL renderer string:.*zink.*(Adreno|freedreno)'
    if [ "${VORTEK_RUNTIME_ENABLED:-0}" = 1 ]; then
        zk_gpu_pattern='OpenGL renderer string:.*zink.*(Adreno|freedreno|Mali|Immortalis|Vortek)'
    fi
    if ! LC_ALL=C grep -Ei "$zk_gpu_pattern" "$zk_probe" >/dev/null ||
            LC_ALL=C grep -Ei '(renderer string|Device:).*(llvmpipe|lavapipe|softpipe|software rasterizer)' "$zk_probe" >/dev/null; then
        rm -f "$zk_probe"
        graphics_record_failure zink_hardware_renderer_mismatch; printf 'ERROR: zink_hardware_renderer_mismatch; see %s\n' "$zk_log" >&2; return 1
    fi
    zk_expected_version=${ZINK_RUNTIME_VERSION:-27.0.0-devel}
    if ! LC_ALL=C awk -v expected="$zk_expected_version" '
        /^OpenGL (core profile )?version string:/ {
            for (i=1; i<NF; i++) if ($i == "Mesa" && $(i+1) == expected) found=1
        } END { exit !found }' "$zk_probe"; then
        rm -f "$zk_probe"
        graphics_record_failure zink_client_version_mismatch; printf 'ERROR: zink_client_version_mismatch; see %s\n' "$zk_log" >&2; return 1
    fi
    rm -f "$zk_probe"
)

proot_probe_zink_dependencies() {
    zk_guest=$2
    case "$zk_guest" in /opt/games-runtime/*) zink_is_component "${zk_guest#/opt/games-runtime/}" || return 1 ;; *) return 1 ;; esac
    proot_exec_bound --kill-on-exit --link2symlink --sysvipc -0 \
        -r "$1" -b /dev -b /proc -b /sys -w /root \
        /usr/bin/env -i HOME=/root PATH=/usr/bin:/bin \
        /bin/sh -ec 'for library in "$1"/lib/*.so* "$1"/lib/dri/*.so; do
            /lib/ld-linux-aarch64.so.1 --library-path "$1/lib:/usr/lib/aarch64-linux-gnu" --list "$library"
        done' sh "$zk_guest"
}

# Shared by Turnip and Vortek after their selected ICD has been configured.
proot_configure_zink() {
    zink_require_selection "${GAMES_ZINK_COMPONENT_ID:-}" || return 1
    case "$PROOT_BINDING_ROLES" in *' ZINK '*) ;; *) graphics_record_failure zink_binding_missing; printf 'ERROR: zink_binding_missing\n' >&2; return 1 ;; esac
    pt_zink_guest="/opt/games-runtime/$GAMES_ZINK_COMPONENT_ID"
    pt_zink_host=$(proot_binding_host_path "$pt_zink_guest") || return 1
    zink_check_payload "$pt_zink_host" "$GAMES_ZINK_COMPONENT_ID" || { printf 'ERROR: zink_payload_invalid:%s\n' "$GAMES_ZINK_COMPONENT_ID" >&2; return 1; }
    GUEST_GL_LIBRARY_PATH="$pt_zink_guest/lib:$GUEST_GL_LIBRARY_PATH"
    zink_activate "$GAMES_ZINK_COMPONENT_ID" "$pt_zink_guest" "$RUNTIME_TRANSLATOR" || return 1
}
