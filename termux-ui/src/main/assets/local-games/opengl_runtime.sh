OPENGL_SERVER_OWNED=0
OPENGL_LOCK_OWNED=0
OPENGL_SOCKET_ID=
# Shared vtest lifecycle. Never export GLIBC paths into Android host tools.
opengl_is_client() {
    case "$1" in mesa-virgl-24.0.0-devel|mesa-virgl-22.1.7|mesa-virgl-19.1.8|mesa-virgl-18.3.0-devel) return 0 ;; *) return 1 ;; esac
}
opengl_is_wined3d() {
    case "$1" in shared-wined3d-10.0|shared-wined3d-8.20|shared-wined3d-8.0.2|shared-wined3d-7.21|shared-wined3d-7.8|shared-wined3d-7.2|shared-wined3d-4.21|shared-wined3d-4.13) return 0 ;; *) return 1 ;; esac
}
opengl_error() { if command -v graphics_record_failure >/dev/null 2>&1; then graphics_record_failure "${1%%[:;]*}"; fi; printf 'ERROR: %s\n' "$*" >&2; return 1; }

# Check both architectures before modifying the prefix. Publication also verifies PE headers.
opengl_require_dll_pair() {
    for ogl_bits in "$1" "$2"; do
        for ogl_dll in d3d8 d3d9 d3d10 d3d10_1 d3d10core d3d11 dxgi ddraw wined3d; do
            [ -s "$ogl_bits/$ogl_dll.dll" ] && [ ! -L "$ogl_bits/$ogl_dll.dll" ] || {
                opengl_error "wined3d_payload_missing:$ogl_bits/$ogl_dll.dll"; return 1;
            }
        done
    done
}
opengl_copy_dll_pair() {
    opengl_require_dll_pair "$1" "$2" || return 1
    mkdir -p "$3/drive_c/windows/system32" "$3/drive_c/windows/syswow64" || return 1
    for ogl_dll in d3d8 d3d9 d3d10 d3d10_1 d3d10core d3d11 dxgi ddraw wined3d; do
        cp "$1/$ogl_dll.dll" "$3/drive_c/windows/system32/$ogl_dll.dll" &&
            cp "$2/$ogl_dll.dll" "$3/drive_c/windows/syswow64/$ogl_dll.dll" || return 1
    done
}

opengl_owner() {
    LD_PRELOAD= LD_LIBRARY_PATH="$TERMUX_FILES_DIR/usr/lib" python3 \
        "${GAMES_RUNTIME_SCRIPT_DIR:-$(dirname "$0")}/virgl_socket_owner.py" \
        "$1" "$TERMUX_FILES_DIR/usr/tmp" "$$" "$OPENGL_SOCKET_ID"
}

opengl_stop_server() {
    if [ "${OPENGL_SERVER_OWNED:-0}" = 1 ]; then
        # The shell has not reaped this child; its PID cannot have been recycled.
        kill "$OPENGL_SERVER_PID" 2>/dev/null || true
        ogl_wait=0
        while kill -0 "$OPENGL_SERVER_PID" 2>/dev/null && [ "$ogl_wait" -lt 3 ]; do
            sleep 1; ogl_wait=$((ogl_wait + 1))
        done
        kill -KILL "$OPENGL_SERVER_PID" 2>/dev/null || true
        wait "$OPENGL_SERVER_PID" 2>/dev/null || true
        OPENGL_SERVER_OWNED=0
    fi
    if [ "${OPENGL_LOCK_OWNED:-0}" = 1 ]; then
        opengl_owner release >> "$OPENGL_LOG" 2>&1 || true
        OPENGL_LOCK_OWNED=0
        OPENGL_SOCKET_ID=
    fi
}

# $1 exact host identity (empty = historical host), $2 launch log.
opengl_start_server() {
    ogl_host=$1
    OPENGL_LOG=$2
    OPENGL_SOCKET="$TERMUX_FILES_DIR/usr/tmp/.virgl_test"
    OPENGL_LOCK="$TERMUX_FILES_DIR/usr/tmp/.games-vtest.lock"
    mkdir -p "$TERMUX_FILES_DIR/usr/tmp" || return 1
    if ogl_claim=$(opengl_owner claim 2>&1); then
        [ -z "$ogl_claim" ] || printf '%s\n' "$ogl_claim" >> "$OPENGL_LOG"
    else
        case $? in
            2) opengl_error "virgl_socket_busy:$ogl_claim" ;;
            *) opengl_error "virgl_session_busy:$ogl_claim" ;;
        esac
        return 1
    fi
    OPENGL_LOCK_OWNED=1
    case "$ogl_host" in
        virglrenderer-host-1.3.0-3|virglrenderer-host-1.1.1-5|virglrenderer-host-1.1.0-19)
            ogl_root="$TERMUX_FILES_DIR/usr/opt/virglrenderer/$ogl_host"
            ogl_bin="$ogl_root/bin/virgl_test_server"
            ogl_lib="$ogl_root/lib:$TERMUX_FILES_DIR/usr/lib"
            set -- --no-fork --use-egl-surfaceless --socket-path "$OPENGL_SOCKET"
            ;;
        '') ogl_bin="$TERMUX_FILES_DIR/usr/glibc/opt/virgl/libvirgl_test_server.so"
            ogl_lib="$TERMUX_FILES_DIR/usr/lib"; set -- ;;
        *) opengl_stop_server; opengl_error "virgl_host_selection_invalid:$ogl_host"; return 1 ;;
    esac
    [ -x "$ogl_bin" ] || { opengl_stop_server; opengl_error "virgl_server_missing:$ogl_bin"; return 1; }
    printf 'VirGL host: id=%s binary=%s protocol=vtest socket=%s\n' "${ogl_host:-environment}" "$ogl_bin" "$OPENGL_SOCKET" >> "$OPENGL_LOG"
    (
        unset LD_PRELOAD GALLIUM_DRIVER LIBGL_ALWAYS_SOFTWARE MESA_LOADER_DRIVER_OVERRIDE BOX64_LIBGL
        unset VK_ICD_FILENAMES VK_DRIVER_FILES
        export LD_LIBRARY_PATH="$ogl_lib" TMPDIR="$TERMUX_FILES_DIR/usr/tmp"
        exec "$ogl_bin" "$@"
    ) >> "$OPENGL_LOG" 2>&1 &
    OPENGL_SERVER_PID=$!
    OPENGL_SERVER_OWNED=1
    ogl_wait=0
    while [ "$ogl_wait" -lt 10 ]; do
        kill -0 "$OPENGL_SERVER_PID" 2>/dev/null || {
            opengl_stop_server; opengl_error "virgl_server_exited; see $OPENGL_LOG (host EGL/library dependencies)"; return 1;
        }
        if [ -S "$OPENGL_SOCKET" ]; then
            if OPENGL_SOCKET_ID=$(opengl_owner identify); then return 0; fi
            opengl_stop_server; opengl_error "virgl_socket_busy:unable to verify the new endpoint"; return 1
        fi
        sleep 1; ogl_wait=$((ogl_wait + 1))
    done
    opengl_stop_server; opengl_error "virgl_socket_timeout; see $OPENGL_LOG"; return 1
}

# The callback creates a real GLX context with the chosen client. A socket alone is insufficient.
opengl_probe_renderer() {
    ogl_probe="$TERMUX_FILES_DIR/usr/tmp/.games-gl-probe.$$"
    if ! "$@" > "$ogl_probe" 2>&1; then
        cat "$ogl_probe" >> "$OPENGL_LOG"; rm -f "$ogl_probe"
        opengl_error "virgl_context_probe_failed; check glxinfo and selected client dependencies in $OPENGL_LOG"; return 1
    fi
    cat "$ogl_probe" >> "$OPENGL_LOG"
    if ! grep -Ei 'OpenGL renderer string:.*virgl' "$ogl_probe" >/dev/null; then
        rm -f "$ogl_probe"; opengl_error "virgl_renderer_mismatch; see $OPENGL_LOG"; return 1
    fi
    rm -f "$ogl_probe"
}
