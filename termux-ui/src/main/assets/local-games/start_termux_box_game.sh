#!/bin/sh
# Games GLIBC Start Script — copied from the Termux-box launcher.
# Usage: sh start_termux_box_game.sh <game_conf_path> [game arguments...]
#
# Starts a TermuxBox Wine container:
# 1. Loads container and system configuration
# 2. Patches box64 ELF and sets up Wine symlinks
# 3. Starts graphics (virgl) and audio (pulseaudio) services
# 4. Launches termux-x11 display
# 5. Starts Wine explorer /desktop=shell
# 6. Enters monitoring loop (type "1" to stop, or touch shutdown/reboot files)

set -u
PS4='+ '
set -x

CONTAINER_CONF="${1:?Usage: $0 <container_conf_path>}"
shift

if [ ! -f "$CONTAINER_CONF" ]; then
    echo "ERROR: Container config not found: $CONTAINER_CONF"
    exit 1
fi

# ---- Fixed paths ----
TERMUX_FILES_DIR="/data/data/com.termux/files"
TERMUX_GLIBC_DIR="$TERMUX_FILES_DIR/usr/glibc"
TERMUX_OPT_DIR="$TERMUX_GLIBC_DIR/opt"
TERMUX_BOX_ROOT="$TERMUX_GLIBC_DIR/termux-box"
TERMUX_BOX_CONFIG_DIR="$TERMUX_BOX_ROOT/config"
GLIBC_BIN="$TERMUX_GLIBC_DIR/bin"
WINE_PID=
TERMUX_BOX_CONTAINER_CONF="$CONTAINER_CONF"
TERMUX_BOX_TRACE_DIR="/sdcard/termux-boxtrace"
TERMUX_BOX_RUN_DIR="$TERMUX_BOX_ROOT/run"
TERMUX_BOX_WINE_LOCK_DIR="$TERMUX_BOX_RUN_DIR/glibc-wine.lock"

# ---- Ensure directories ----
mkdir -p "$TERMUX_BOX_TRACE_DIR"
mkdir -p "$TERMUX_BOX_ROOT" "$TERMUX_BOX_RUN_DIR"

# ---- Helpers ----
# Fonts come from the prebuilt prefix; shared locales are prepared during glibc installation.
# These helpers only verify readiness and select the locale; they never generate or repair it.
GAMES_RUNTIME_SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
. "$GAMES_RUNTIME_SCRIPT_DIR/zink_runtime.sh"
. "$GAMES_RUNTIME_SCRIPT_DIR/vortek_runtime.sh"
. "$GAMES_RUNTIME_SCRIPT_DIR/glibc_prefix_extras.sh"
. "$GAMES_RUNTIME_SCRIPT_DIR/native_runtime_components.sh"
. "$GAMES_RUNTIME_SCRIPT_DIR/native_wine_desktop.sh"
. "$GAMES_RUNTIME_SCRIPT_DIR/opengl_runtime.sh"
# install_games_controller_runtime / games_controller_dll_overrides: the patched xinput/dinput DLLs and wine-bridge.exe
. "$GAMES_RUNTIME_SCRIPT_DIR/controller_runtime.sh"
# x_server_start / x_server_kill_all: legacy termux-x11 or the Xlorie package
X_SERVER_DIR="$GAMES_RUNTIME_SCRIPT_DIR"
. "$X_SERVER_DIR/x_server_common.sh"

# Run command with CPU affinity if taskset is available and functional,
# otherwise fall back to direct execution.
default_primary_cores() {
    _core_count=$(getconf _NPROCESSORS_ONLN 2>/dev/null || true)
    case "$_core_count" in ''|*[!0-9]*|0) _core_count=1 ;; esac
    if [ "$_core_count" -le 1 ]; then
        printf '0\n'
    else
        printf '%s-%s\n' "$((_core_count / 2))" "$((_core_count - 1))"
    fi
}

run_with_affinity() {
    _configured_cores="${PRIMARY_CORES:-}"
    _fallback_cores=$(default_primary_cores)
    if command -v taskset >/dev/null 2>&1; then
        if [ -n "$_configured_cores" ] && taskset -c "$_configured_cores" true 2>/dev/null; then
            taskset -c "$_configured_cores" "$@"
            return
        fi
        if taskset -c "$_fallback_cores" true 2>/dev/null; then
            taskset -c "$_fallback_cores" "$@"
            return
        fi
    fi
    "$@"
}

# Mobox's package default is 4-7/0-3. Games normalizes the copied launcher for
# the current process cpuset without changing the original Termux-box script.
normalize_cpu_affinity() {
    _allowed=$(sed -n 's/^Cpus_allowed_list:[[:space:]]*//p' /proc/self/status 2>/dev/null | sed -n '1p')
    case "$_allowed" in
        [0-9]*-[0-9]*) case "$_allowed" in *,*) _allowed= ;; esac ;;
        [0-9]*) case "$_allowed" in *[!0-9]*) _allowed= ;; esac ;;
        *) _allowed= ;;
    esac
    if [ -n "$_allowed" ]; then
        case "$_allowed" in
            *-*)
                _first=${_allowed%-*}
                _last=${_allowed#*-}
                _count=$((_last - _first + 1))
                if [ "$_count" -gt 1 ]; then
                    _middle=$((_first + _count / 2))
                    PRIMARY_CORES="$_middle-$_last"
                    SECONDARY_CORES="$_first-$((_middle - 1))"
                else
                    PRIMARY_CORES=$_first
                    SECONDARY_CORES=$_first
                fi
                ;;
            *) PRIMARY_CORES=$_allowed; SECONDARY_CORES=$_allowed ;;
        esac
    else
        PRIMARY_CORES=$(default_primary_cores)
        SECONDARY_CORES=$PRIMARY_CORES
    fi
    export PRIMARY_CORES SECONDARY_CORES
}

# ---- Load configuration ----
# Design: container.conf is the SINGLE source of container-specific configuration.
# All runtime defaults are hardcoded here. Files in config/ are optional overrides
# managed by the settings UI and are sourced only if they exist.
apply_container_env_vars() {
    if [ -n "${TERMUX_BOX_ENV_VARS:-}" ]; then
        for _env_pair in $TERMUX_BOX_ENV_VARS; do
            case "$_env_pair" in
                *=\ *) eval "export $_env_pair" ;;
                *=*) eval "export ${_env_pair%%=*}='${_env_pair#*=}'" ;;
            esac
        done
    fi
    for _env_key in ${TERMUX_BOX_INHERITED_ENV_KEYS:-}; do
        if _env_value=$(printenv "$_env_key"); then
            export "$_env_key=$_env_value"
        fi
    done
}

load_configs() {
    # ---- 1. Source container.conf (mandatory — contains all container-specific config) ----
    . "$TERMUX_BOX_CONTAINER_CONF"

    # ---- 2. Resolve container-specific variables (with defaults aligned to Winlator) ----
    export TERMUX_BOX_CONTAINER_DIR="${TERMUX_BOX_CONTAINER_DIR:-$TERMUX_BOX_ROOT/containers/container-1}"
    export TERMUX_BOX_CONTAINER_PREFIX="${TERMUX_BOX_CONTAINER_PREFIX:-$TERMUX_BOX_CONTAINER_DIR/prefix}"
    export WINE_PATH="$TERMUX_GLIBC_DIR/${TERMUX_BOX_WINE_PACKAGE:?wine_package_required}"
    export WINEPREFIX="$TERMUX_BOX_CONTAINER_PREFIX"
    export RESOLUTION="${TERMUX_BOX_RESOLUTION:-1280x720}"
    export TERMUX_BOX_TRANSLATOR="${TERMUX_BOX_TRANSLATOR:-box64}"
    # The Android/Bionic Vulkan broker is hosted by termux-x11.
    export TERMUX_VULKAN_BROKER_SOCKET="$TERMUX_FILES_DIR/usr/tmp/.vortek/V0"
    if [ -z "${LC_ALL:-}" ] && [ -f "$TERMUX_OPT_DIR/locale.conf" ]; then
        LC_ALL=$(sed -n '1p' "$TERMUX_OPT_DIR/locale.conf")
    fi
    export LC_ALL="${LC_ALL:-en_US.utf8}"
    export PREFIX="${PREFIX:-$TERMUX_FILES_DIR/usr}"

    # ---- 3. Apply container envVars (Winlator-aligned) ----
    apply_container_env_vars

    # ---- 4. Hardcoded runtime defaults ----
    export BOX64_LD_LIBRARY_PATH="$WINE_PATH/lib64:$WINE_PATH/lib64/wine/x86_64-unix:$WINE_PATH/lib:$WINE_PATH/lib/wine/x86_64-unix:$TERMUX_GLIBC_DIR/lib/x86_64-linux-gnu"
    export DXVK_CONFIG_FILE="$TERMUX_OPT_DIR/dxvk.conf"
    export FONTCONFIG_PATH="$TERMUX_GLIBC_DIR/etc/fonts"
    export BOX64_PATH="$TERMUX_GLIBC_DIR/bin"
    export BOX64_MMAP32="${BOX64_MMAP32:-1}"
    export DXVK_ASYNC="${DXVK_ASYNC:-1}"
    export VKD3D_FEATURE_LEVEL="${VKD3D_FEATURE_LEVEL:-12_0}"
    export tu_allow_oob_indirect_ubo_loads=true
    export PRIMARY_CORES="${PRIMARY_CORES:-0-1}"

    # Apply box64 preset (Winlator-aligned)
    TERMUX_BOX_BOX64_PRESET="${TERMUX_BOX_BOX64_PRESET:-INTERMEDIATE}"
    case "$TERMUX_BOX_BOX64_PRESET" in
        STABILITY)     export BOX64_DYNAREC_SAFEFLAGS=2 BOX64_DYNAREC_FASTNAN=0 BOX64_DYNAREC_FASTROUND=0 BOX64_DYNAREC_X87DOUBLE=1 BOX64_DYNAREC_BIGBLOCK=0 BOX64_DYNAREC_STRONGMEM=2 BOX64_DYNAREC_FORWARD=128 BOX64_DYNAREC_CALLRET=0 ;;
        CONSERVATIVE)  export BOX64_DYNAREC_SAFEFLAGS=2 BOX64_DYNAREC_FASTNAN=0 BOX64_DYNAREC_FASTROUND=0 BOX64_DYNAREC_X87DOUBLE=1 BOX64_DYNAREC_BIGBLOCK=1 BOX64_DYNAREC_STRONGMEM=1 BOX64_DYNAREC_FORWARD=128 BOX64_DYNAREC_CALLRET=0 ;;
        INTERMEDIATE)  export BOX64_DYNAREC_SAFEFLAGS=2 BOX64_DYNAREC_FASTNAN=1 BOX64_DYNAREC_FASTROUND=0 BOX64_DYNAREC_X87DOUBLE=1 BOX64_DYNAREC_BIGBLOCK=2 BOX64_DYNAREC_STRONGMEM=0 BOX64_DYNAREC_FORWARD=128 BOX64_DYNAREC_CALLRET=0 ;;
        PERFORMANCE)   export BOX64_DYNAREC_SAFEFLAGS=1 BOX64_DYNAREC_FASTNAN=1 BOX64_DYNAREC_FASTROUND=1 BOX64_DYNAREC_X87DOUBLE=0 BOX64_DYNAREC_BIGBLOCK=3 BOX64_DYNAREC_STRONGMEM=0 BOX64_DYNAREC_FORWARD=512 BOX64_DYNAREC_CALLRET=1 ;;
    esac

    # HUD mode (Winlator-aligned: 0=off, 1=simple fps, 2=full)
    TERMUX_BOX_HUD_MODE="${TERMUX_BOX_HUD_MODE:-0}"
    case "$TERMUX_BOX_HUD_MODE" in
        0) unset MESA_LOADER_DRIVER_OVERRIDE ;;  # No overlay
        1) export GALLIUM_HUD=fps ;;
        2) export GALLIUM_HUD=simple,fps,cpu,VRAM-usage ;;
    esac

    # ---- 5. Load package-provided Mobox settings, then Termux-box overrides ----
    for config_dir in "$TERMUX_OPT_DIR/conf" "$TERMUX_BOX_CONFIG_DIR"; do
        [ -d "$config_dir" ] || continue
        for config_file in "$config_dir"/*.conf; do
            [ -f "$config_file" ] || continue
            case "$(basename "$config_file")" in
                cores.conf|debug.conf|dynarec_preset.conf|force_compatibility.conf|hud.conf|\
                tu_debug.conf|virgl.conf|winedevice_startup.conf|wineesync.conf|\
                wsi_debug.conf|wsi_present.conf) . "$config_file" ;;
            esac
        done
    done
    for config_dir in "$TERMUX_OPT_DIR/conf/dynarec" "$TERMUX_BOX_CONFIG_DIR/dynarec"; do
        [ -d "$config_dir" ] || continue
        for config_file in "$config_dir"/*.conf; do
            [ -f "$config_file" ] && . "$config_file"
        done
    done

    # Container-specific values are authoritative over package defaults.
    apply_container_env_vars
}

# ---- Debug mode ----
apply_debug_mode() {
    case "${DEBUG_MODE:-0}" in
        0)
            export MESA_NO_ERROR=1
            export WINEDEBUG=-all
            export BOX64_LOG=0
            export BOX64_NOBANNER=1
            export BOX64_SHOWSEGV=0
            export BOX64_DLSYM_ERROR=0
            export BOX64_DYNAREC_MISSING=0
            unset BOX64_TRACE_FILE
            ;;
        1)
            export MESA_NO_ERROR=0
            unset WINEDEBUG
            export BOX64_LOG=1
            export BOX64_NOBANNER=0
            export BOX64_SHOWSEGV=1
            export BOX64_DLSYM_ERROR=0
            export BOX64_DYNAREC_MISSING=1
            export BOX64_TRACE_FILE="$TERMUX_BOX_TRACE_DIR/trace-%pid.txt"
            ;;
        2)
            export MESA_NO_ERROR=0
            export WINEDEBUG=warn+all
            export BOX64_LOG=1
            export BOX64_NOBANNER=0
            export BOX64_SHOWSEGV=1
            export BOX64_DLSYM_ERROR=1
            export BOX64_DYNAREC_MISSING=1
            export BOX64_TRACE_FILE="$TERMUX_BOX_TRACE_DIR/trace-%pid.txt"
            ;;
        3)
            export MESA_NO_ERROR=0
            export WINEDEBUG=+all
            export BOX64_LOG=1
            export BOX64_NOBANNER=0
            export BOX64_SHOWSEGV=1
            export BOX64_DLSYM_ERROR=1
            export BOX64_DYNAREC_MISSING=1
            ;;
    esac
}

# The debug presets are defaults. They overwrite variables that are already in the environment, including the ones the
# user set in the game's Environment variables (for example WINEDEBUG), so remember those values and put them back.
snapshot_user_env() {
    _user_env=
    for _env_key in ${TERMUX_BOX_INHERITED_ENV_KEYS:-}; do
        if _env_value=$(printenv "$_env_key"); then
            _env_quoted=$(printf '%s' "$_env_value" | sed "s/'/'\\\\''/g")
            _user_env="${_user_env}export $_env_key='$_env_quoted'
"
        fi
    done
}

restore_user_env() {
    apply_container_env_vars
    [ -z "$_user_env" ] || eval "$_user_env"
}

ensure_launch_log() {
    _launch_log=${TERMUX_BOX_LAUNCH_LOG:-}
    [ -n "$_launch_log" ] || return 0
    mkdir -p "$(dirname "$_launch_log")" || {
        echo "ERROR: Cannot create program launch log directory: $_launch_log"
        return 1
    }
    : >> "$_launch_log" || {
        echo "ERROR: Cannot open program launch log: $_launch_log"
        return 1
    }
}

start_x11_when_ready() {
    _x11_socket="$PREFIX/tmp/.X11-unix/X0"
    rm -f "$_x11_socket" "$PREFIX/tmp/.X0-lock" 2>/dev/null || true
    X_SERVER_SCREEN="${RESOLUTION:-1280x720}x24"
    x_server_start :0 "${TERMUX_BOX_LAUNCH_LOG:-/dev/null}"
    x_server_wait_ready :0 && return 0
    echo "ERROR: X server display :0 did not become ready ($(x_server_backend))."
    return 1
}

# ---- Single-instance lock ----
release_single_instance_lock() {
    if [ -f "$TERMUX_BOX_WINE_LOCK_DIR/pid" ] && [ "$(cat "$TERMUX_BOX_WINE_LOCK_DIR/pid" 2>/dev/null)" = "$$" ]; then
        rm -rf "$TERMUX_BOX_WINE_LOCK_DIR"
    fi
}

acquire_single_instance_lock() {
    if [ -f "$TERMUX_BOX_WINE_LOCK_DIR/pid" ]; then
        old_pid=$(cat "$TERMUX_BOX_WINE_LOCK_DIR/pid" 2>/dev/null || true)
        if [ -n "$old_pid" ] && ! kill -0 "$old_pid" >/dev/null 2>&1; then
            echo "Removing stale Termux Box wine lock: $old_pid"
            rm -rf "$TERMUX_BOX_WINE_LOCK_DIR"
        fi
    fi
    if ! mkdir "$TERMUX_BOX_WINE_LOCK_DIR" >/dev/null 2>&1; then
        echo "Another glibc wine container is already running."
        echo "Stop it before starting this container."
        exit 1
    fi
    echo $$ >"$TERMUX_BOX_WINE_LOCK_DIR/pid"
    # Cleanup on interrupt: kill wine process group, stop services, then exit
    trap 'echo; echo "Stopping container..."; kill "$WINE_PID" 2>/dev/null; wait "$WINE_PID" 2>/dev/null; native_run_box64 "$WINE_PATH/bin/wineserver" -k >/dev/null 2>&1; stop_all; release_single_instance_lock; exit 130' INT TERM
    # Cleanup on normal exit
    trap 'native_run_box64 "$WINE_PATH/bin/wineserver" -k >/dev/null 2>&1; stop_all; release_single_instance_lock' EXIT
}

# ---- Runtime package check ----
ensure_runtime_packages() {
    echo "[1/4] Checking runtime packages"
    require_native_wine_runtime || exit 1
    missing=0
    if [ ! -f "$WINE_PATH/bin/wine" ]; then
        echo "Missing wine runtime: $WINE_PATH/bin/wine"
        missing=1
    fi
    if [ ! -f "$WINE_PATH/bin/wineserver" ]; then
        echo "Missing wine runtime: $WINE_PATH/bin/wineserver"
        missing=1
    fi
    resolve_native_box64 || exit 1
    if [ "$missing" = "1" ]; then
        echo "Install required packages from Package Manager first."
        exit 1
    fi
}

# ---- Stop all running services ----
stop_all() {
    x_server_kill_all
    rm -rf "$PREFIX/tmp/pulse-"* >/dev/null 2>&1 || true
    pulseaudio -k >/dev/null 2>&1 || true
    unset PULSE_SERVER
    pkill pulseaudio >/dev/null 2>&1 || true
    opengl_stop_server
}

# ---- Resolution ----
resolve_resolution() {
    RESOLUTION="${TERMUX_BOX_RESOLUTION:-${RESOLUTION:-1280x720}}"
    case "$RESOLUTION" in
        *[!0-9x]*|*x*x*|x*|*x)
            echo "Invalid program display resolution: $RESOLUTION"
            exit 2
            ;;
    esac
    resolution_width=${RESOLUTION%%x*}
    resolution_height=${RESOLUTION#*x}
    [ "$resolution_width" -gt 0 ] 2>/dev/null &&
        [ "$resolution_height" -gt 0 ] 2>/dev/null || {
        echo "Invalid program display resolution: $RESOLUTION"
        exit 2
    }
    export RESOLUTION
}

# ============================================================
# Main
# ============================================================

load_configs
resolve_native_box64 || exit 1
normalize_cpu_affinity
snapshot_user_env
apply_debug_mode
restore_user_env
# Selected profile fields are authoritative over arbitrary environment overrides.
. "$CONTAINER_CONF"
ensure_launch_log || exit 1
resolve_resolution
acquire_single_instance_lock
ensure_runtime_packages
apply_native_graphics_component || exit 1

# Stop previous services, then start fresh
stop_all

echo "[2/4] Starting graphics and audio services"
if command -v pulseaudio >/dev/null 2>&1; then
    pulseaudio --start --load="module-native-protocol-tcp auth-ip-acl=127.0.0.1 auth-anonymous=1" --exit-idle-time=-1 || true
fi
start_x11_when_ready || exit 1
x_server_log_dimensions :0 "$RESOLUTION" "$TERMUX_BOX_WINE_PACKAGE" "${TERMUX_BOX_LAUNCH_LOG:-/dev/null}"
if [ "${VORTEK_RUNTIME_ENABLED:-0}" = 1 ]; then
    native_probe_vortek() {
        set --
        vr_option=$(vortek_probe_option "$TERMUX_BOX_DXWRAPPER")
        [ -z "$vr_option" ] || set -- "$vr_option"
        DISPLAY=:0 zink_run_client timeout 20 "$NATIVE_GLIBC_LOADER" --library-path "$NATIVE_GL_LIBRARY_PATH" "$VORTEK_RUNTIME_HOST_ROOT/bin/vortek-probe" "$@"
    }
    vortek_probe_renderer "${TERMUX_BOX_LAUNCH_LOG:-/dev/null}" native_probe_vortek || exit 1
fi
if [ "${ZINK_RUNTIME_ENABLED:-0}" = 1 ]; then
    native_probe_zink() {
        DISPLAY=:0 zink_run_client timeout 15 "$NATIVE_GLIBC_LOADER" --library-path "$NATIVE_GL_LIBRARY_PATH" \
            "$GAMES_RUNTIME_SCRIPT_DIR/opengl-tools/glxinfo" -B
    }
    zink_probe_renderer "${TERMUX_BOX_LAUNCH_LOG:-/dev/null}" native_probe_zink || exit 1
fi
if [ "$NATIVE_VIRGL" = 1 ]; then
    ogl_host=${GAMES_VIRGL_RENDERER_ID:-}
    case "$TERMUX_BOX_GRAPHICS_DRIVER:$ogl_host" in mesa-virgl-*:*) [ -n "$ogl_host" ] || ogl_host=virglrenderer-host-1.3.0-3 ;; esac
    opengl_start_server "$ogl_host" "${TERMUX_BOX_LAUNCH_LOG:-/dev/null}" || exit 1
    native_probe_gl() {
        [ -x "$TERMUX_GLIBC_DIR/bin/glxinfo" ] || { echo 'Install mesa-demos-glibc (glxinfo)'; return 1; }
        DISPLAY=:0 timeout 15 "$NATIVE_GLIBC_LOADER" --library-path "$NATIVE_GL_LIBRARY_PATH" "$TERMUX_GLIBC_DIR/bin/glxinfo" -B
    }
    opengl_probe_renderer native_probe_gl || exit 1
fi

# Setup Wine binaries
chmod +x "$WINE_PATH/bin/wine" "$WINE_PATH/bin/wineserver" >/dev/null 2>&1 || true
# Critical: clear bionic LD_PRELOAD before running glibc binaries
unset LD_PRELOAD

# The selected translator belongs to this container. Missing optional resources
# fail explicitly instead of silently falling back to Box64.
run_container_wine() {
    GAMES_EFFECTIVE_CPU_CORES="${GAMES_CPU_CORES:-${GAMES_CPU_CORES_32:-}}"
    if [ -n "$GAMES_EFFECTIVE_CPU_CORES" ] && command -v taskset >/dev/null 2>&1; then
        case "$GAMES_EFFECTIVE_CPU_CORES" in *[!0-9,-]*|'') echo "Invalid CPU affinity: $GAMES_EFFECTIVE_CPU_CORES"; return 2 ;; esac
        case "$TERMUX_BOX_TRANSLATOR" in
            box64) zink_run_client taskset -c "$GAMES_EFFECTIVE_CPU_CORES" "$NATIVE_GLIBC_LOADER" --library-path "${NATIVE_GL_LIBRARY_PATH:-$TERMUX_GLIBC_DIR/lib}" "$NATIVE_BOX64_BIN" "$WINE_PATH/bin/wine" "$@"; return $? ;;
            hangover) taskset -c "$GAMES_EFFECTIVE_CPU_CORES" "$TERMUX_GLIBC_DIR/bin/hangover" "$WINE_PATH/bin/wine" "$@"; return $? ;;
            fex) taskset -c "$GAMES_EFFECTIVE_CPU_CORES" "$TERMUX_GLIBC_DIR/bin/FEXInterpreter" "$WINE_PATH/bin/wine" "$@"; return $? ;;
        esac
    fi
    case "$TERMUX_BOX_TRANSLATOR" in
        box64) native_run_box64 "$WINE_PATH/bin/wine" "$@" ;;
        hangover)
            [ -x "$TERMUX_GLIBC_DIR/bin/hangover" ] || {
                echo "ERROR: Missing Hangover translator"; return 127;
            }
            "$TERMUX_GLIBC_DIR/bin/hangover" "$WINE_PATH/bin/wine" "$@" ;;
        fex)
            [ -x "$TERMUX_GLIBC_DIR/bin/FEXInterpreter" ] || {
                echo "ERROR: Missing FEX translator"; return 127;
            }
            "$TERMUX_GLIBC_DIR/bin/FEXInterpreter" "$WINE_PATH/bin/wine" "$@"
            ;;
        *) echo "ERROR: Unsupported translator: $TERMUX_BOX_TRANSLATOR"; return 127 ;;
    esac
}

apply_game_options() {
    # GAMES_SHOW_FPS is displayed by the Android session host for every renderer.
    case "${GAMES_MOUSE_WARP:-}" in
        disable|force)
            run_container_wine reg add 'HKCU\Software\Wine\X11 Driver' /v MouseWarpOverride \
                /t REG_SZ /d "$GAMES_MOUSE_WARP" /f >/dev/null 2>&1 || true
            ;;
    esac
    case "${GAMES_WINE_DPI:-}" in
        96|120|144|192)
            run_container_wine reg add 'HKCU\Control Panel\Desktop' /v LogPixels \
                /t REG_DWORD /d "$GAMES_WINE_DPI" /f >/dev/null 2>&1 || true
            ;;
    esac
    case "${GAMES_WINE_FONT:-}" in
        Tahoma|Arial|'Segoe UI')
            run_container_wine reg add 'HKCU\Software\Microsoft\Windows NT\CurrentVersion\FontSubstitutes' \
                /v 'MS Shell Dlg' /t REG_SZ /d "$GAMES_WINE_FONT" /f >/dev/null 2>&1 || true
            ;;
    esac
    case "${GAMES_WINE_BACKGROUND:-}" in
        '') ;;
        *) run_container_wine reg add 'HKCU\Control Panel\Desktop' /v Wallpaper /t REG_SZ \
            /d "$GAMES_WINE_BACKGROUND" /f >/dev/null 2>&1 || true ;;
    esac
    apply_native_wine_theme || return 1
    case "${GAMES_WINDOWS_VERSION:-}" in
        'Windows 7'|'Windows 10'|'Windows 11')
            run_container_wine reg add 'HKCU\Software\Wine' /v Version /t REG_SZ \
                /d "$GAMES_WINDOWS_VERSION" /f >/dev/null 2>&1 || true ;;
    esac
    for drive in D E; do
        eval target='${GAMES_DRIVE_'$drive':-}'
        case "$target" in ''|*'..'*) continue ;; esac
        [ -d "$target" ] || continue
        rm -f "$WINEPREFIX/dosdevices/$(printf '%s' "$drive" | tr A-Z a-z):" 2>/dev/null || true
        ln -s "$target" "$WINEPREFIX/dosdevices/$(printf '%s' "$drive" | tr A-Z a-z):" || true
    done
}

# Check that container was bootstrapped
echo "[3/4] Checking container initialization"
if [ ! -e "$WINEPREFIX/.termux-box-bootstrap-done" ]; then
    echo "ERROR: Container prefix not initialized."
    echo "The Wine prefix has not been bootstrapped. Re-create the container or run bootstrap manually."
    exit 1
fi
ensure_games_wine_fonts || exit 1
ensure_games_cjk_locale || exit 1
apply_native_dx_component || exit 1
apply_game_options || exit 1

# Release the controller DLLs into the Wine runtime (Wine loads them as builtin DLLs from there) and wine-bridge.exe
# into this prefix. Both the app and DLLs must use the selected input API flags.
if install_games_controller_runtime "$WINEPREFIX" "$GAMES_RUNTIME_SCRIPT_DIR" "$WINE_PATH"; then
    CONTROLLER_WRAPPER=$GAMES_WINE_BRIDGE_WINDOWS_PATH
else
    echo "ERROR: controller runtime could not be installed." >&2
    exit 1
fi

# The game profile may override the runtime locale without changing the shared
# Termux GLIBC locale setting.
case "${GAMES_LOCALE:-}" in
    en_US.UTF-8|en_US.utf8) export LANG=en_US.utf8 LC_ALL=en_US.utf8 ;;
    zh_CN.UTF-8|zh_CN.utf8) export LANG=zh_CN.UTF-8 LC_ALL=zh_CN.UTF-8 ;;
esac

export PULSE_SERVER=127.0.0.1

# External storage symlink
ln -sf $(df -H 2>/dev/null | grep -o "/storage/....-....") "$WINEPREFIX/dosdevices/f:" >/dev/null 2>&1 || true

# Locale
LC_ALL="${LC_ALL:-$(cat "$TERMUX_BOX_CONFIG_DIR/locale.conf" 2>/dev/null)}"
if [ -z "$LC_ALL" ]; then
    LC_ALL="en_US.utf8"
fi

# Apply both input library settings, independently of the axis/button mapper.
WINE_DLL_OVERRIDES="${NATIVE_D3D_OVERRIDES};$(games_controller_dll_overrides)"
[ -z "${GAMES_DLL_D3D:-}" ] || echo "Explicit Direct3D DLL override: $GAMES_DLL_D3D supersedes selected layer"
[ -n "${GAMES_DLL_D3D:-}" ] && WINE_DLL_OVERRIDES="${WINE_DLL_OVERRIDES}d3d8,d3d9,d3d10core,d3d11,dxgi=${GAMES_DLL_D3D};"
[ -n "${GAMES_DLL_DSOUND:-}" ] && WINE_DLL_OVERRIDES="${WINE_DLL_OVERRIDES}dsound=${GAMES_DLL_DSOUND};"
[ -n "${GAMES_DLL_DMUSIC:-}" ] && WINE_DLL_OVERRIDES="${WINE_DLL_OVERRIDES}dmusic=${GAMES_DLL_DMUSIC};"
[ -n "${GAMES_DLL_DSHOW:-}" ] && WINE_DLL_OVERRIDES="${WINE_DLL_OVERRIDES}quartz=${GAMES_DLL_DSHOW};"
[ -n "${GAMES_DLL_DPLAY:-}" ] && WINE_DLL_OVERRIDES="${WINE_DLL_OVERRIDES}dplayx=${GAMES_DLL_DPLAY};"
# The value has to be assigned: a bare `export WINEDLLOVERRIDES` exports nothing while the variable is unset, so
# neither the controller DLLs nor the D3D/audio overrides would reach Wine.
[ -n "$WINE_DLL_OVERRIDES" ] && export WINEDLLOVERRIDES="$WINE_DLL_OVERRIDES" || unset WINEDLLOVERRIDES

# Mount the imported root below Z:, which is the mapping established by the
# existing Termux-box prefix bootstrap, then use the same explorer desktop path.
echo "[4/4] Starting Wine container: ${TERMUX_BOX_CONTAINER_NAME:-unknown}"
case "${TERMUX_BOX_GAME_ID:-}" in
    ''|*[!A-Za-z0-9._-]*) echo "Invalid program id"; exit 2 ;;
esac
[ -d "${TERMUX_BOX_GAME_ROOT:-}" ] || { echo "Program root is unavailable"; exit 2; }
[ -d "${TERMUX_BOX_GAME_WORKDIR:-}" ] || { echo "Program working directory is unavailable"; exit 2; }
GAME_MOUNT_ROOT="$TERMUX_FILES_DIR/front/mounts"
GAME_MOUNT="$GAME_MOUNT_ROOT/$TERMUX_BOX_GAME_ID"
mkdir -p "$GAME_MOUNT_ROOT"
rm -f "$GAME_MOUNT" 2>/dev/null || true
ln -s "$TERMUX_BOX_GAME_ROOT" "$GAME_MOUNT" || exit 2
cd "$TERMUX_BOX_GAME_WORKDIR" || exit 2
# Desktop-only launch: open the bare Wine virtual desktop and do NOT run the game executable.
if [ "${TERMUX_BOX_DESKTOP_ONLY:-0}" = 1 ]; then
    printf 'Wine launch mode: desktop-only (%s)\n' "$RESOLUTION"
    . "$GAMES_RUNTIME_SCRIPT_DIR/wine_shared_storage.sh"
    wine_shared_storage_resolve "$TERMUX_FILES_DIR/home" || true
    wine_shared_storage_drive "$WINEPREFIX" "$WINE_SHARED_SOURCE" "$TERMUX_BOX_GAME_ROOT" \
        >>"${TERMUX_BOX_LAUNCH_LOG:-/dev/null}" 2>&1 || true
    DISPLAY=:0 LC_ALL="$LC_ALL" run_container_wine explorer /desktop=shell,"$RESOLUTION" \
        "$CONTROLLER_WRAPPER" /desktop-service \
        >>"${TERMUX_BOX_LAUNCH_LOG:-/dev/null}" 2>&1 &
else
    # Direct game launches still address their executable through the original G: game root.
    rm -f "$WINEPREFIX/dosdevices/g:" 2>/dev/null || true
    ln -s "$TERMUX_BOX_GAME_ROOT" "$WINEPREFIX/dosdevices/g:" || exit 2
    GAME_EXECUTABLE=$(printf '%s' "$TERMUX_BOX_GAME_EXECUTABLE" | sed 's|/|\\|g')
    WINDOWS_TARGET="G:\\$GAME_EXECUTABLE"
    # The game is started through wine-bridge.exe (the Wine end of the controller bridge) when it is installed.
    case "${GAMES_WINE_VIRTUAL_DESKTOP:-1}" in
        1) printf 'Wine launch mode: virtual-desktop (%s)\n' "$RESOLUTION"
           set -- explorer "/desktop=shell,$RESOLUTION" ${CONTROLLER_WRAPPER:+"$CONTROLLER_WRAPPER"} "$WINDOWS_TARGET" "$@" ;;
        0) printf 'Wine launch mode: program-only\n'
           [ -n "$CONTROLLER_WRAPPER" ] || { printf 'program_window_bridge_missing\n' >&2; exit 2; }
           set -- "$CONTROLLER_WRAPPER" /borderless "$RESOLUTION" "$WINDOWS_TARGET" "$@" ;;
        *) printf 'invalid_wine_virtual_desktop\n' >&2; exit 2 ;;
    esac
    DISPLAY=:0 LC_ALL="$LC_ALL" run_container_wine "$@" >>"${TERMUX_BOX_LAUNCH_LOG:-/dev/null}" 2>&1 &
fi
WINE_PID=$!

if [ "${STARTUP_WINEDEVICE_MODE:-1}" = "0" ]; then
    native_run_box64 "$WINE_PATH/bin/wine" taskkill /f /im services.exe >/dev/null 2>&1 &
fi

# GameSessionActivity owns the embedded X11 view.

echo "Container PID: $WINE_PID"
echo "To stop: kill $WINE_PID or press Ctrl+C"

# Wait for wine to exit
if wait "$WINE_PID"; then WINE_EXIT=0; else WINE_EXIT=$?; fi
echo "Container stopped."
exit "$WINE_EXIT"
