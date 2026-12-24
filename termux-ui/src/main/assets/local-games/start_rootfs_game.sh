#!/bin/sh
# RootFS/PRoot game launcher. Private Base64 LaunchSpec v6 (embedded) or v7 (frozen bindings).

set -u

SPEC_PATH=${1:?Usage: start_rootfs_game.sh <launch-spec>}
SCRIPT_PATH=$(realpath "$0" 2>/dev/null) || {
    printf '%s\n' launch_script_unreadable >&2
    exit 2
}
TERMUX_FILES_DIR=$(dirname "$(dirname "$(dirname "$SCRIPT_PATH")")")
GAMES_PRIVATE_ROOT="$TERMUX_FILES_DIR/front"
# Winlator-style: one shared, always-current RootFS every container's proot session mounts with
# `-r` -- never a per-containerId copy (see setup_rootfs_runtime.sh, which publishes it, and
# GameStoragePaths.getSharedRootfsDirectory(), which RootfsProotBackend resolves RUNTIME_ROOT_PATH
# from below).
SHARED_ROOTFS_CONTAINER_DIRECTORY="$TERMUX_FILES_DIR/usr/var/lib/proot-distro/games-shared-rootfs"
SHARED_ROOTFS="$SHARED_ROOTFS_CONTAINER_DIRECTORY/rootfs"
TEMPLATE_CACHE_DIR="$TERMUX_FILES_DIR/front/wine/templates"
# TEMPLATE_PREFIX_ARCHIVE itself is resolved later, once WINE_PACKAGE is known (decoded from the
# launch spec below) -- see rootfs_prefix_warmup.sh's resolve_template_prefix_archive(), called
# right before this file's own (fallback) warmup_rootfs_prefix call further down.
PROOT_BIN="$TERMUX_FILES_DIR/usr/bin/proot"
SEQUENCE=0
PROOT_PID=
DISPLAY_PID=
VIRGL_PID=
GUEST_GL_LIBRARY_PATH=/usr/lib/aarch64-linux-gnu
GUEST_PULSE_SERVER=0
LOG_TAIL_PID=
AUDIO_OWNED=0
TASK_LOCK_OWNED=0
CANCELLED=0
# This marker is internal, never supplied by a profile or inherited launcher.
unset GAMES_LAUNCH_TOKEN

decode_text() { printf '%s' "$1" | base64 -d; }
fail_before_events() { printf '%s\n' "$1" >&2; exit 2; }

[ -f "$SPEC_PATH" ] || fail_before_events launch_spec_missing

TASK_ID=
SPEC_SCHEMA=
PROOT_BINDINGS_PRESENT=0
GAME_ID=
GAME_ROOT=
EXECUTABLE=
WORKING_DIRECTORY=
PREFIX_PATH=
WINE_PACKAGE=
GRAPHICS_DRIVER=
DX_WRAPPER=
AUDIO_DRIVER=
RESOLUTION=
BOX64_PRESET=
INPUT_PROFILE_ID=
LAUNCH_EXECUTION_MODE=
RUNTIME_BACKEND_TYPE=
ROOTFS_PACKAGE=
RUNTIME_ROOT_PATH=
HOME_PATH=
DESKTOP_ONLY=0
EVENT_PATH=
LOG_PATH=
LOCK_PATH=
CANCEL_PATH=
TIMEOUT_SECONDS=
ARGUMENT_COUNT=
ENVIRONMENT_COUNT=
ACTUAL_ARGUMENT_COUNT=0
ACTUAL_ENVIRONMENT_COUNT=0
PENDING_ENV_KEY=
set --

while IFS= read -r line || [ -n "$line" ]; do
    key=${line%%=*}
    value=${line#*=}
    [ "$key" != "$line" ] || fail_before_events invalid_launch_spec_line
    case "$key" in
        schemaVersion) SPEC_SCHEMA=$value ;;
        bindingCount)
            [ "$SPEC_SCHEMA" = 7 ] && [ "$PROOT_BINDINGS_PRESENT" = 0 ] || fail_before_events invalid_proot_bindings
            [ -f "$TERMUX_FILES_DIR/front/runtime/proot_component_bindings.sh" ] || fail_before_events proot_binding_helper_missing
            . "$TERMUX_FILES_DIR/front/runtime/proot_component_bindings.sh"
            PROOT_BINDINGS_PRESENT=1
            proot_binding_field "$key" "$value" || fail_before_events invalid_proot_bindings
            ;;
        binding.*)
            [ "$PROOT_BINDINGS_PRESENT" = 1 ] || fail_before_events invalid_proot_bindings
            proot_binding_field "$key" "$value" || fail_before_events invalid_proot_bindings
            ;;
        timeoutSeconds) TIMEOUT_SECONDS=$value ;;
        argumentCount) ARGUMENT_COUNT=$value ;;
        environmentCount) ENVIRONMENT_COUNT=$value ;;
        taskId) TASK_ID=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        gameId) GAME_ID=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        gameRootPath) GAME_ROOT=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        executable) EXECUTABLE=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        workingDirectory) WORKING_DIRECTORY=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        prefixPath) PREFIX_PATH=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        winePackage) WINE_PACKAGE=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        graphicsDriver) GRAPHICS_DRIVER=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        dxWrapper) DX_WRAPPER=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        audioDriver) AUDIO_DRIVER=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        resolution) RESOLUTION=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        box64Preset) BOX64_PRESET=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        xinputEnabled|dinputEnabled) case "$value" in 0|1) ;; *) fail_before_events invalid_input_api_flag ;; esac ;;
        inputProfileId) INPUT_PROFILE_ID=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        launchExecutionMode) LAUNCH_EXECUTION_MODE=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        runtimeBackendType) RUNTIME_BACKEND_TYPE=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        rootfsPackage) ROOTFS_PACKAGE=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        runtimeRootPath) RUNTIME_ROOT_PATH=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        homeDirectory) HOME_PATH=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        desktopOnly) DESKTOP_ONLY=$value ;;
        eventPath) EVENT_PATH=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        logPath) LOG_PATH=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        lockPath) LOCK_PATH=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        cancelPath) CANCEL_PATH=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64 ;;
        argument.*)
            decoded=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64
            set -- "$@" "$decoded"
            ACTUAL_ARGUMENT_COUNT=$((ACTUAL_ARGUMENT_COUNT + 1))
            ;;
        environment.*.key)
            [ -z "$PENDING_ENV_KEY" ] || fail_before_events invalid_launch_environment_pair
            PENDING_ENV_KEY=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64
            case "$PENDING_ENV_KEY" in ''|[0-9]*|*[!A-Za-z0-9_]*) fail_before_events invalid_launch_environment_key ;; esac
            case "$PENDING_ENV_KEY" in
                OPENGL_*|ogl_*|NATIVE_GL_*|GUEST_GL_*|ZINK_RUNTIME_*|zk_*|VORTEK_*|vr_*|TERMUX_VULKAN_BROKER_SOCKET|PATH|HOME|USER|LOGNAME|TMPDIR|LD_*|PROOT_*|TERMUX_*|WINEPREFIX|DISPLAY|PULSE_SERVER|SCRIPT_PATH|SPEC_PATH|GAMES_SESSION_SPEC|GAMES_LAUNCH_TOKEN|PB_*|pb_*|pbf_*|pbd_*)
                    fail_before_events reserved_launch_environment_key
                    ;;
            esac
            ;;
        environment.*.value)
            [ -n "$PENDING_ENV_KEY" ] || fail_before_events invalid_launch_environment_pair
            decoded=$(decode_text "$value") || fail_before_events invalid_launch_spec_base64
            export "$PENDING_ENV_KEY=$decoded"
            PENDING_ENV_KEY=
            ACTUAL_ENVIRONMENT_COUNT=$((ACTUAL_ENVIRONMENT_COUNT + 1))
            ;;
        *) fail_before_events unknown_launch_spec_field ;;
    esac
done < "$SPEC_PATH"

case "$SPEC_SCHEMA" in
    6) [ "$PROOT_BINDINGS_PRESENT" = 0 ] || fail_before_events invalid_proot_bindings ;;
    7) [ "$PROOT_BINDINGS_PRESENT" = 1 ] && proot_bindings_complete || fail_before_events invalid_proot_bindings ;;
    *) fail_before_events unsupported_launch_spec_schema ;;
esac
if [ "$PROOT_BINDINGS_PRESENT" = 0 ]; then
    PROOT_BINDING_ROLES=' '
    proot_exec_bound() { exec "$PROOT_BIN" "$@"; }
fi
[ "$RUNTIME_BACKEND_TYPE" = rootfs_proot ] || fail_before_events runtime_backend_script_mismatch
case "$DESKTOP_ONLY" in 0|1) ;; *) fail_before_events invalid_desktop_only ;; esac
case "${GAMES_WINE_VIRTUAL_DESKTOP:-1}" in 0|1) ;; *) fail_before_events invalid_wine_virtual_desktop ;; esac
case "$TASK_ID" in ''|*[!A-Za-z0-9._-]*) fail_before_events invalid_task_id ;; esac
case "$GAME_ID" in ''|*[!A-Za-z0-9._-]*) fail_before_events invalid_game_id ;; esac
case "$ROOTFS_PACKAGE" in ''|*[!A-Za-z0-9._-]*) fail_before_events invalid_rootfs_package ;; esac
case "$WINE_PACKAGE" in ''|*[!A-Za-z0-9._-]*) fail_before_events invalid_wine_package ;; esac
case "$ARGUMENT_COUNT" in ''|*[!0-9]*) fail_before_events invalid_launch_spec_number ;; esac
case "$ENVIRONMENT_COUNT" in ''|*[!0-9]*) fail_before_events invalid_launch_spec_number ;; esac
case "$TIMEOUT_SECONDS" in ''|*[!0-9]*) fail_before_events invalid_launch_spec_number ;; esac
[ "$ACTUAL_ARGUMENT_COUNT" -eq "$ARGUMENT_COUNT" ] || fail_before_events launch_argument_count_mismatch
[ "$ACTUAL_ENVIRONMENT_COUNT" -eq "$ENVIRONMENT_COUNT" ] || fail_before_events launch_environment_count_mismatch
[ -z "$PENDING_ENV_KEY" ] || fail_before_events invalid_launch_environment_pair
GAMES_LAUNCH_TOKEN=$TASK_ID:$$
[ "$ARGUMENT_COUNT" -le 256 ] || fail_before_events launch_argument_count_out_of_range
[ "$ENVIRONMENT_COUNT" -le 256 ] || fail_before_events launch_environment_count_out_of_range
[ "$TIMEOUT_SECONDS" -ge 30 ] && [ "$TIMEOUT_SECONDS" -le 86400 ] || fail_before_events launch_timeout_out_of_range
case "$LAUNCH_EXECUTION_MODE" in app_shell|terminal_session) ;; *) fail_before_events invalid_launch_execution_mode ;; esac
case "$INPUT_PROFILE_ID" in
    xinput|dinput) ;;
    xinput:*|dinput:*)
        profile_number=${INPUT_PROFILE_ID#*:}
        case "$profile_number" in ''|*[!0-9]*|0*) fail_before_events invalid_input_profile ;; esac
        [ "$profile_number" -le 999999 ] || fail_before_events invalid_input_profile
        ;;
    *) fail_before_events invalid_input_profile ;;
esac

validate_private_path() {
    case "$1" in "$GAMES_PRIVATE_ROOT"/*) ;; *) fail_before_events launch_private_path_required ;; esac
    case "$1" in *'/../'*|*/..|*/./*) fail_before_events invalid_launch_private_path ;; esac
}
validate_private_path "$PREFIX_PATH"
validate_private_path "$HOME_PATH"
validate_private_path "$EVENT_PATH"
validate_private_path "$LOG_PATH"
validate_private_path "$LOCK_PATH"
validate_private_path "$CANCEL_PATH"
# Must be exactly the one shared RootFS every container mounts -- there is no more per-container
# path pattern to validate against (see SHARED_ROOTFS above).
[ "$RUNTIME_ROOT_PATH" = "$SHARED_ROOTFS" ] || fail_before_events rootfs_path_outside_termux_runtime

emit() {
    SEQUENCE=$((SEQUENCE + 1))
    now=$(date +%s)
    printf '{"schemaVersion":1,"taskId":"%s","sequence":%s,"state":"%s","stage":"%s","progress":%s,"timestamp":%s000,"pid":%s,"exitCode":%s,"errorCode":"%s","recoverable":%s,"message":"%s","logRef":"%s"}\n' \
        "$TASK_ID" "$SEQUENCE" "$1" "$2" "$3" "$now" "$$" "$4" "$5" "$6" "$7" "$LOG_PATH" >> "$EVENT_PATH"
}

# Internal ownership marker inherited by every child, even after reparenting.
GAMES_SESSION_SPEC=$(realpath "$SPEC_PATH") || fail_before_events launch_spec_missing
export GAMES_SESSION_SPEC

mkdir -p "$(dirname "$EVENT_PATH")" "$(dirname "$LOG_PATH")" \
    "$(dirname "$LOCK_PATH")" "$(dirname "$CANCEL_PATH")" "$PREFIX_PATH" "$HOME_PATH"
: > "$EVENT_PATH"
: > "$LOG_PATH"
# Late host commands must not create display/audio/Wine after cancellation.
if [ -e "$CANCEL_PATH" ]; then
    emit CANCELLED COMPLETE 100 null cancelled false cancelled_before_host_start
    exit 0
fi
if [ "$LAUNCH_EXECUTION_MODE" = terminal_session ]; then
    printf 'Local Programs RootFS task: %s\nLog: %s\n\n' "$TASK_ID" "$LOG_PATH"
    tail -n +1 -f "$LOG_PATH" &
    LOG_TAIL_PID=$!
fi
exec >> "$LOG_PATH" 2>&1
PS4='+ '
set -x
printf '%s\n' 'Verbose command tracing enabled.'

# Wine services can daemonize and outlive PRoot. Never use their names or their
# current parent PID as ownership: only this launch's inherited, exact marker.
session_pids() {
    for session_proc in /proc/[0-9]*; do
        [ -r "$session_proc/environ" ] || continue
        if (tr '\000' '\n' < "$session_proc/environ" |
                grep -Fxq "GAMES_LAUNCH_TOKEN=$GAMES_LAUNCH_TOKEN") 2>/dev/null; then
            printf '%s\n' "${session_proc##*/}"
        fi
    done
}

signal_session() {
    for session_pid in $(session_pids); do
        # Recheck ownership immediately before signalling (PID reuse).
        if (tr '\000' '\n' < "/proc/$session_pid/environ" |
                grep -Fxq "GAMES_LAUNCH_TOKEN=$GAMES_LAUNCH_TOKEN") 2>/dev/null; then
            kill "-$1" "$session_pid" 2>/dev/null || true
        fi
    done
}

stop_owned_session() {
    if [ -n "$PROOT_PID" ]; then
        kill "$PROOT_PID" 2>/dev/null || true
        session_wait=0
        while kill -0 "$PROOT_PID" 2>/dev/null && [ "$session_wait" -lt 25 ]; do
            sleep 1
            session_wait=$((session_wait + 1))
        done
        ! kill -0 "$PROOT_PID" 2>/dev/null || kill -9 "$PROOT_PID" 2>/dev/null || true
        session_wait=0
        while kill -0 "$PROOT_PID" 2>/dev/null && [ "$session_wait" -lt 3 ]; do
            sleep 1
            session_wait=$((session_wait + 1))
        done
        # Do not wait forever on an uninterruptible tracer, even after SIGKILL.
        ! kill -0 "$PROOT_PID" 2>/dev/null || return 1
        wait "$PROOT_PID" 2>/dev/null || true
        PROOT_PID=
    fi
    [ -n "$(session_pids)" ] || return 0
    signal_session TERM
    session_wait=0
    while [ -n "$(session_pids)" ] && [ "$session_wait" -lt 3 ]; do
        sleep 1
        session_wait=$((session_wait + 1))
    done
    [ -n "$(session_pids)" ] || return 0
    signal_session KILL
    session_wait=0
    while [ -n "$(session_pids)" ] && [ "$session_wait" -lt 3 ]; do
        sleep 1
        session_wait=$((session_wait + 1))
    done
    [ -z "$(session_pids)" ]
}

terminal_failure() {
    if ! stop_owned_session; then
        printf 'Session cleanup failed while handling %s\n' "$1" >&2
        set -- rootfs_session_cleanup_failed null false
    fi
    emit FAILED COMPLETE 100 "${2:-null}" "$1" "${3:-false}" "$1"
    exit 1
}

cleanup() {
    stop_owned_session || printf '%s\n' 'Session cleanup failed on launcher exit' >&2
    if command -v opengl_stop_server >/dev/null 2>&1; then opengl_stop_server; fi
    [ -z "$DISPLAY_PID" ] || kill "$DISPLAY_PID" 2>/dev/null || true
    if [ "$AUDIO_OWNED" = 1 ]; then
        unset PULSE_SERVER
        pulseaudio --kill >/dev/null 2>&1 || true
        AUDIO_OWNED=0
    fi
    [ -z "$LOG_TAIL_PID" ] || kill "$LOG_TAIL_PID" 2>/dev/null || true
    if [ "$TASK_LOCK_OWNED" = 1 ] && [ -f "$LOCK_PATH/pid" ] && \
        [ "$(sed -n '1p' "$LOCK_PATH/pid" 2>/dev/null)" = "$$" ]; then
        rm -f "$LOCK_PATH/pid"
        rmdir "$LOCK_PATH" 2>/dev/null || true
    fi
}
on_signal() {
    CANCELLED=1
    : > "$CANCEL_PATH"
    [ -z "$PROOT_PID" ] || kill "$PROOT_PID" 2>/dev/null || true
}
trap cleanup EXIT
trap on_signal HUP INT TERM

emit RUNNING PRECHECK 5 null '' false precheck
[ -x "$PROOT_BIN" ] || terminal_failure proot_runtime_missing null true
ROOTFS_CANONICAL=$(realpath "$RUNTIME_ROOT_PATH" 2>/dev/null) || terminal_failure rootfs_unreadable null true
SHARED_ROOTFS_CANONICAL=$(realpath "$SHARED_ROOTFS" 2>/dev/null) || terminal_failure rootfs_unreadable null true
[ "$ROOTFS_CANONICAL" = "$SHARED_ROOTFS_CANONICAL" ] || \
    terminal_failure rootfs_path_outside_termux_runtime
[ -d "$ROOTFS_CANONICAL" ] || terminal_failure rootfs_unreadable null true
[ -x "$ROOTFS_CANONICAL/usr/bin/env" ] || terminal_failure rootfs_env_missing null true
RUNTIME_MANIFEST="$ROOTFS_CANONICAL/etc/wine-runtime.properties"
[ -f "$RUNTIME_MANIFEST" ] || terminal_failure rootfs_runtime_manifest_missing null true

manifest_value() {
    awk -F= -v expected_key="$1" '
        $1 == expected_key { sub(/^[^=]*=/, ""); print; found=1; exit }
        END { if (!found) exit 1 }
    ' "$RUNTIME_MANIFEST"
}
manifest_has() {
    awk -F= -v expected_key="$1" -v expected_value="$2" '
        $1 == expected_key {
            found=1
            count=split($2, values, ",")
            for (item=1; item<=count; item++) if (values[item] == expected_value) matched=1
            exit
        }
        END { if (!found || !matched) exit 1 }
    ' "$RUNTIME_MANIFEST"
}

MANIFEST_SCHEMA=$(manifest_value schemaVersion 2>/dev/null) || terminal_failure rootfs_runtime_manifest_unsupported
[ "$(manifest_value baseImage 2>/dev/null)" = ubuntu:resolute ] &&
    [ "$(manifest_value recipeVersion 2>/dev/null)" = 13 ] || terminal_failure rootfs_ubuntu_setup_required
. "$(dirname "$SCRIPT_PATH")/opengl_runtime.sh"
. "$(dirname "$SCRIPT_PATH")/zink_runtime.sh"
. "$(dirname "$SCRIPT_PATH")/vortek_runtime.sh"
. "$(dirname "$SCRIPT_PATH")/proot_turnip_runtime.sh"
. "$(dirname "$SCRIPT_PATH")/proot_dxvk_runtime.sh"
case "$MANIFEST_SCHEMA" in 1|2|3) ;; *) terminal_failure rootfs_runtime_manifest_unsupported ;; esac
if [ "$MANIFEST_SCHEMA" != 1 ]; then
    [ "$(manifest_value runtimeBackend 2>/dev/null)" = rootfs_proot ] || terminal_failure rootfs_runtime_backend_mismatch
    [ "$(manifest_value architecture 2>/dev/null)" = aarch64 ] || terminal_failure rootfs_architecture_mismatch
    case "$(uname -m)" in aarch64|arm64) ;; *) terminal_failure host_architecture_unsupported ;; esac
    manifest_has audioDrivers "$AUDIO_DRIVER" || terminal_failure rootfs_audio_driver_missing
fi
if [ "$MANIFEST_SCHEMA" = 3 ]; then
    [ "$SPEC_SCHEMA" = 7 ] && [ "$(manifest_value layout)" = external-components-v1 ] ||
        terminal_failure rootfs_configuration_prepare_required null true
else
    case "$WINE_PACKAGE" in custom-wine-?*) ;; *)
        manifest_has runtimePackages "$WINE_PACKAGE" || terminal_failure rootfs_runtime_package_missing ;;
    esac
    case "$DX_WRAPPER" in custom-dxvk-?*|shared-dxvk-verteck-1.10.3|shared-dxvk-3.2.1|shared-dxvk-3.1.1|shared-dxvk-3.0.2|shared-dxvk-2.7.1|shared-dxvk-2.6.2|shared-dxvk-2.5.3|shared-dxvk-2.4.1|shared-dxvk-2.3.1|shared-dxvk-2.2|shared-dxvk-2.1|shared-dxvk-2.0|shared-dxvk-gplasync-3.1.1-1|shared-dxvk-gplasync-3.0-1|shared-dxvk-gplasync-2.7.1-1|shared-dxvk-gplasync-2.6.2-1|shared-dxvk-gplasync-2.5.3-1|shared-dxvk-gplasync-2.4.1-1|shared-dxvk-gplasync-2.3.1-1|shared-dxvk-gplasync-2.1-4) ;; *)
        opengl_is_wined3d "$DX_WRAPPER" || manifest_has dxWrappers "$DX_WRAPPER" || terminal_failure rootfs_dx_wrapper_missing ;;
    esac
fi
vortek_is_component "$GRAPHICS_DRIVER" || proot_is_turnip "$GRAPHICS_DRIVER" || opengl_is_client "$GRAPHICS_DRIVER" || manifest_has graphicsDrivers "$GRAPHICS_DRIVER" || terminal_failure rootfs_graphics_driver_missing
case "$GRAPHICS_DRIVER" in rootfs-virgl-mesa|mesa-virgl-*)
    case "$DX_WRAPPER" in rootfs-wined3d) ;; *) opengl_is_wined3d "$DX_WRAPPER" || terminal_failure runtime_combination_unsupported:virgl_vulkan ;; esac ;;
esac
warmup_fail() { terminal_failure "$1" null true; }
. "$(dirname "$SCRIPT_PATH")/rootfs_prefix_warmup.sh"
# x_server_require / x_server_start / x_server_kill_all: legacy termux-x11 or the Xlorie package
X_SERVER_DIR="$(dirname "$SCRIPT_PATH")"
. "$X_SERVER_DIR/x_server_common.sh"
# Launch-only: switching the built-in i386 DLL does not change or rebuild the prefix.
configure_hangover_emulator() {
    [ "$RUNTIME_TRANSLATOR" = hangover ] || return 0
    case "${GAMES_HANGOVER_EMULATOR:-wowbox64}" in
        ''|wowbox64) HODLL=wowbox64.dll ;;
        fex) HODLL=libwow64fex.dll ;;
        *) warmup_fail hangover_emulator_invalid; return 1 ;;
    esac
    HODLL64=libarm64ecfex.dll
    hangover_dll_root="${SELECTED_CUSTOM_WINE_ROOT:-/usr}/lib/wine/aarch64-windows"
    for hangover_dll in "$HODLL" "$HODLL64"; do
        hangover_dll_host=$(rootfs_component_host "$hangover_dll_root/$hangover_dll") || return 1
        [ -s "$hangover_dll_host" ] || {
            warmup_fail "hangover_emulator_dll_missing:$hangover_dll"
            return 1
        }
    done
    export HODLL HODLL64
}

resolve_rootfs_translator
configure_hangover_emulator

ROOT_CANONICAL=$(realpath "$GAME_ROOT" 2>/dev/null) || terminal_failure game_root_unreadable null true
# The reserved built-in entry is resolved by Wine, never against the host game directory.
WINE_FILE_BROWSER=0
if [ "$EXECUTABLE" = .wine-builtins/winefile.exe ]; then
    WINE_FILE_BROWSER=1
else
    EXE_CANONICAL=$(realpath "$GAME_ROOT/$EXECUTABLE" 2>/dev/null) || terminal_failure game_executable_unreadable null true
fi
if [ "$WORKING_DIRECTORY" = . ]; then
    WORK_CANONICAL=$ROOT_CANONICAL
else
    WORK_CANONICAL=$(realpath "$GAME_ROOT/$WORKING_DIRECTORY" 2>/dev/null) || terminal_failure game_workdir_unreadable null true
fi
if [ "$WINE_FILE_BROWSER" = 0 ]; then
    case "$EXE_CANONICAL/" in "$ROOT_CANONICAL"/*) ;; *) terminal_failure game_executable_outside_root ;; esac
    [ -f "$EXE_CANONICAL" ] || terminal_failure game_executable_unreadable null true
fi
case "$WORK_CANONICAL/" in "$ROOT_CANONICAL"/*) ;; *) terminal_failure game_workdir_outside_root ;; esac
[ -d "$WORK_CANONICAL" ] || terminal_failure game_workdir_unreadable null true
[ -d "$ROOTFS_CANONICAL/mnt/games/game" ] && \
    [ -d "$ROOTFS_CANONICAL/mnt/games/prefix" ] || \
    terminal_failure rootfs_mountpoints_missing null true
GUEST_GAME_ROOT=/mnt/games/game
GUEST_PREFIX=/mnt/games/prefix
GUEST_EXECUTABLE="$GUEST_GAME_ROOT/$EXECUTABLE"
GUEST_LOCALE=C.UTF-8
if [ "$WORKING_DIRECTORY" = . ]; then
    GUEST_WORKING_DIRECTORY=$GUEST_GAME_ROOT
else
    GUEST_WORKING_DIRECTORY="$GUEST_GAME_ROOT/$WORKING_DIRECTORY"
fi

mkdir "$LOCK_PATH" 2>/dev/null || terminal_failure launch_task_locked null true
printf '%s\n' "$$" > "$LOCK_PATH/pid"
TASK_LOCK_OWNED=1

emit RUNNING PREPARING_PREFIX 25 null '' false preparing_prefix
export WINEPREFIX="$GUEST_PREFIX"
export DISPLAY=:0
export PULSE_SERVER=127.0.0.1
# Xorg runs on the Termux host while the GLIBC client sees its tmpfs at /tmp.
export TERMUX_VULKAN_BROKER_SOCKET="$TERMUX_FILES_DIR/usr/tmp/.vortek/V0"
export RESOLUTION
export GAMES_RUNTIME_PACKAGE="$WINE_PACKAGE"
export GAMES_DX_WRAPPER="$DX_WRAPPER"
# Standalone Box64 and Hangover's WowBox64 consume this preset. Hangover's FEX DLLs
# use their own configuration and ignore it.
case "$BOX64_PRESET" in
    STABILITY) export BOX64_PROFILE=safest ;;
    PERFORMANCE) export BOX64_PROFILE=fastest ;;
    *) export BOX64_PROFILE=default ;;
esac
# wine's esync/fsync backends need working POSIX shared memory (shm_open under /dev/shm) and/or
# futex2, neither reliably available inside this proot rootfs -- esync_init fails outright
# ("shm_open: No such file or directory") rather than degrading gracefully. Force the plain
# server-side synchronization wine falls back to without these, which does work under proot.
export WINEESYNC=0
export WINEFSYNC=0
unset LD_PRELOAD

. "$(dirname "$SCRIPT_PATH")/wine_shared_storage.sh"
wine_shared_storage_resolve "$TERMUX_FILES_DIR/home" || true

# NOTE: run_rootfs_command `exec`s proot, so a backgrounded call has $! == proot's own pid (kill and the
# wait loops below then act on proot itself, not on an intermediate subshell). Never call it as a bare
# foreground command -- that would replace this whole script; use a ( ... ) subshell, as run_rootfs_wine does.
run_rootfs_command() {
    # Export only in the PRoot subshell: host cleanup helpers must not acquire it.
    zink_client_environment
    vortek_client_environment
    export GAMES_LAUNCH_TOKEN
    if [ "$GUEST_PULSE_SERVER" = 1 ]; then
        wine_shared_proot_exec --kill-on-exit --link2symlink --sysvipc -0 \
            -r "$ROOTFS_CANONICAL" \
            -b /dev -b /proc -b /sys \
            -b "$TERMUX_FILES_DIR/usr/tmp:/tmp" \
            -b "$TERMUX_FILES_DIR/usr/tmp:/data/data/com.termux/files/usr/tmp" \
            -b "$(dirname "$SCRIPT_PATH")/opengl-tools:/opt/games-runtime/diagnostics" \
            -b "$HOME_PATH:/root" \
            -b "$ROOT_CANONICAL:$GUEST_GAME_ROOT" \
            -b "$PREFIX_PATH:$GUEST_PREFIX" \
            -w "$GUEST_WORKING_DIRECTORY" \
            /usr/bin/env -u FONTCONFIG_PATH -u FONTCONFIG_FILE -u FONTCONFIG_SYSROOT \
            HOME=/root USER=root LOGNAME=root LANG="$GUEST_LOCALE" LC_ALL="$GUEST_LOCALE" \
            PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
            FONTCONFIG_PATH=/etc/fonts FONTCONFIG_FILE=/etc/fonts/fonts.conf \
            XDG_DATA_DIRS=/usr/local/share:/usr/share DISPLAY=:0 PULSE_SERVER=127.0.0.1 \
            WINEPREFIX="$GUEST_PREFIX" \
            LD_LIBRARY_PATH="$GUEST_GL_LIBRARY_PATH" \
            BOX64_LD_LIBRARY_PATH="$GUEST_BOX64_LIBRARY_PATH" \
            "$@"
    else
        wine_shared_proot_exec --kill-on-exit --link2symlink --sysvipc -0 \
            -r "$ROOTFS_CANONICAL" \
            -b /dev -b /proc -b /sys \
            -b "$TERMUX_FILES_DIR/usr/tmp:/tmp" \
            -b "$TERMUX_FILES_DIR/usr/tmp:/data/data/com.termux/files/usr/tmp" \
            -b "$(dirname "$SCRIPT_PATH")/opengl-tools:/opt/games-runtime/diagnostics" \
            -b "$HOME_PATH:/root" \
            -b "$ROOT_CANONICAL:$GUEST_GAME_ROOT" \
            -b "$PREFIX_PATH:$GUEST_PREFIX" \
            -w "$GUEST_WORKING_DIRECTORY" \
            /usr/bin/env -u PULSE_SERVER -u FONTCONFIG_PATH -u FONTCONFIG_FILE \
            -u FONTCONFIG_SYSROOT HOME=/root USER=root LOGNAME=root LANG="$GUEST_LOCALE" \
            LC_ALL="$GUEST_LOCALE" \
            PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
            FONTCONFIG_PATH=/etc/fonts FONTCONFIG_FILE=/etc/fonts/fonts.conf \
            XDG_DATA_DIRS=/usr/local/share:/usr/share DISPLAY=:0 WINEPREFIX="$GUEST_PREFIX" \
            LD_LIBRARY_PATH="$GUEST_GL_LIBRARY_PATH" \
            BOX64_LD_LIBRARY_PATH="$GUEST_BOX64_LIBRARY_PATH" \
            "$@"
    fi
}

# Runs the command, forwards a TERM/INT/HUP to it, then lets wineserver exit cleanly before proot ends the
# session. proot's --kill-on-exit SIGKILLs a wineserver that is still alive, and a SIGKILLed wineserver has
# not saved the registry (it saves on a timer and on a clean exit), so without this a `reg add`, or whatever
# the game wrote to the registry in its last stretch, is lost.
GAME_SESSION_SCRIPT=$(cat <<'EOS'
"$@" &
pid=$!
trap 'kill "$pid" 2>/dev/null' TERM INT HUP
wait "$pid"
rc=$?
while kill -0 "$pid" 2>/dev/null; do wait "$pid"; rc=$?; done
trap - TERM INT HUP
$GAMES_WINESERVER -k >/dev/null 2>&1
timeout 15 $GAMES_WINESERVER -w >/dev/null 2>&1
exit $rc
EOS
)
run_game_session() {
    if [ -n "${GUEST_WINESERVER:-}" ]; then
        run_rootfs_command GAMES_WINESERVER="$GUEST_WINESERVER" /bin/sh -c "$GAME_SESSION_SCRIPT" \
            game-session "$@"
    else
        run_rootfs_command "$@"
    fi
}

run_rootfs_wine() {
    if [ "$RUNTIME_TRANSLATOR" = hangover ]; then
        ( run_game_session "$GUEST_COMMAND" "$@" )
    else
        ( run_game_session "$GUEST_COMMAND" "$GUEST_WINE" "$@" )
    fi
}

apply_rootfs_game_options() {
    # GAMES_SHOW_FPS is displayed by the Android session host for every renderer.
    case "${GAMES_WINE_DPI:-}" in
        96|120|144|192) run_rootfs_wine reg add 'HKCU\Control Panel\Desktop' /v LogPixels \
            /t REG_DWORD /d "$GAMES_WINE_DPI" /f >> "$LOG_PATH" 2>&1 || true ;;
    esac
    case "${GAMES_WINE_FONT:-}" in
        Tahoma|Arial|'Segoe UI') run_rootfs_wine reg add \
            'HKCU\Software\Microsoft\Windows NT\CurrentVersion\FontSubstitutes' \
            /v 'MS Shell Dlg' /t REG_SZ /d "$GAMES_WINE_FONT" /f >> "$LOG_PATH" 2>&1 || true ;;
    esac
    case "${GAMES_WINE_BACKGROUND:-}" in
        '') ;;
        *) run_rootfs_wine reg add 'HKCU\Control Panel\Desktop' /v Wallpaper /t REG_SZ \
            /d "$GAMES_WINE_BACKGROUND" /f >> "$LOG_PATH" 2>&1 || true ;;
    esac
    case "${GAMES_WINE_THEME:-}" in
        light|dark) run_rootfs_wine reg add \
            'HKCU\Software\Microsoft\Windows\CurrentVersion\ThemeManager' /v AppsUseLightTheme \
            /t REG_DWORD /d "$( [ "$GAMES_WINE_THEME" = light ] && echo 1 || echo 0 )" \
            /f >> "$LOG_PATH" 2>&1 || true ;;
    esac
    case "${GAMES_MOUSE_WARP:-}" in
        disable|force) run_rootfs_wine reg add 'HKCU\Software\Wine\X11 Driver' \
            /v MouseWarpOverride /t REG_SZ /d "$GAMES_MOUSE_WARP" /f >> "$LOG_PATH" 2>&1 || true ;;
    esac
    case "${GAMES_WINDOWS_VERSION:-}" in
        'Windows 7'|'Windows 10'|'Windows 11') run_rootfs_wine reg add 'HKCU\Software\Wine' \
            /v Version /t REG_SZ /d "$GAMES_WINDOWS_VERSION" /f >> "$LOG_PATH" 2>&1 || true ;;
    esac
    for drive in D E; do
        eval target='${GAMES_DRIVE_'$drive':-}'
        case "$target" in ''|*'..'*) continue ;; esac
        [ -d "$target" ] || continue
        rm -f "$PREFIX_PATH/dosdevices/$(printf '%s' "$drive" | tr A-Z a-z):" 2>/dev/null || true
        ln -s "$target" "$PREFIX_PATH/dosdevices/$(printf '%s' "$drive" | tr A-Z a-z):" || true
    done
}

case "$PROOT_BINDING_ROLES" in *' TURNIP '*)
    proot_is_turnip "$GRAPHICS_DRIVER" || terminal_failure rootfs_configuration_prepare_required null true ;;
esac
case "$PROOT_BINDING_ROLES" in *' VORTEK '*)
    vortek_is_component "$GRAPHICS_DRIVER" || terminal_failure rootfs_configuration_prepare_required null true ;;
esac
emit RUNNING STARTING_DISPLAY 45 null '' false starting_display
zink_clear_environment
GUEST_GL_LIBRARY_PATH=/usr/lib/aarch64-linux-gnu
case "$GRAPHICS_DRIVER" in
    mesa-virgl-24.0.0-devel|mesa-virgl-22.1.7|mesa-virgl-19.1.8|mesa-virgl-18.3.0-devel|rootfs-virgl-mesa)
        export GALLIUM_DRIVER=virpipe
        unset LIBGL_ALWAYS_SOFTWARE MESA_LOADER_DRIVER_OVERRIDE VK_ICD_FILENAMES VK_DRIVER_FILES
        if opengl_is_client "$GRAPHICS_DRIVER"; then
            GUEST_GL_LIBRARY_PATH="/opt/games-runtime/$GRAPHICS_DRIVER/lib:/usr/lib/aarch64-linux-gnu"
            export BOX64_LIBGL="/opt/games-runtime/$GRAPHICS_DRIVER/lib/libGL.so.1"
            ogl_client_host=$(proot_binding_host_path "$BOX64_LIBGL") || terminal_failure rootfs_binding_missing
            [ -s "$ogl_client_host" ] || terminal_failure virgl_client_library_missing
        else
            export BOX64_LIBGL=libGL.so.1
        fi
        export VTEST_SOCKET_NAME=/data/data/com.termux/files/usr/tmp/.virgl_test
        ;;
    rootfs-llvmpipe)
        export LIBGL_ALWAYS_SOFTWARE=1
        export GALLIUM_DRIVER=llvmpipe
        export LP_NUM_THREADS=${LP_NUM_THREADS:-4}
        ;;
    shared-vortek-client-r1)
        vortek_proot_configure >> "$LOG_PATH" 2>&1 || terminal_failure vortek_payload_or_configuration_invalid null true
        ;;
    native-turnip-*|custom-turnip-*)
        proot_configure_turnip >> "$LOG_PATH" 2>&1 || terminal_failure rootfs_turnip_payload_invalid null true
        if [ "${ZINK_RUNTIME_ENABLED:-0}" = 1 ]; then
            (proot_probe_zink_dependencies "$ROOTFS_CANONICAL" "/opt/games-runtime/$GAMES_ZINK_COMPONENT_ID") \
                >> "$LOG_PATH" 2>&1 || terminal_failure zink_dependencies_missing null true
        fi
        ( proot_probe_turnip_dependencies "$ROOTFS_CANONICAL" "/opt/games-runtime/$GRAPHICS_DRIVER/lib" ) \
            >> "$LOG_PATH" 2>&1 || terminal_failure rootfs_turnip_dependencies_missing null true
        ;;
    *) terminal_failure renderer_unsupported null true ;;
esac
x_server_require || terminal_failure "$X_SERVER_MISSING_ID" null true
X_SERVER_SCREEN="${RESOLUTION}x24"
x_server_start :0 "$LOG_PATH"
DISPLAY_PID=$X_SERVER_PID
x_server_wait_ready :0 || terminal_failure x_server_not_ready null true
x_server_log_dimensions :0 "$RESOLUTION" "$WINE_PACKAGE" "$LOG_PATH"
if [ "${VORTEK_RUNTIME_ENABLED:-0}" = 1 ]; then
    rootfs_probe_vortek() {
        set --
        vr_option=$(vortek_probe_option "$DX_WRAPPER")
        [ -z "$vr_option" ] || set -- "$vr_option"
        (run_rootfs_command /usr/bin/timeout 20 /lib/ld-linux-aarch64.so.1 "$VORTEK_RUNTIME_GUEST_ROOT/bin/vortek-probe" "$@")
    }
    vortek_probe_renderer "$LOG_PATH" rootfs_probe_vortek || terminal_failure vortek_device_probe_failed null true
fi
if [ "${ZINK_RUNTIME_ENABLED:-0}" = 1 ]; then
    rootfs_probe_zink() {
        (run_rootfs_command /usr/bin/timeout 15 /lib/ld-linux-aarch64.so.1 /opt/games-runtime/diagnostics/glxinfo -B)
    }
    zink_probe_renderer "$LOG_PATH" rootfs_probe_zink || terminal_failure zink_context_probe_failed null true
fi
case "$GRAPHICS_DRIVER" in rootfs-virgl-mesa|mesa-virgl-*)
    ogl_host=${GAMES_VIRGL_RENDERER_ID:-}
    if opengl_is_client "$GRAPHICS_DRIVER" && [ -z "$ogl_host" ]; then ogl_host=virglrenderer-host-1.3.0-3; fi
    opengl_start_server "$ogl_host" "$LOG_PATH" || terminal_failure virgl_server_not_ready null true
    printf 'VirGL client: id=%s libGL=%s\n' "$GRAPHICS_DRIVER" "$BOX64_LIBGL" >> "$LOG_PATH"
    [ -x "$(dirname "$SCRIPT_PATH")/opengl-tools/glxinfo" ] || terminal_failure virgl_diagnostics_missing null true
    # The original tool names Termux's GLIBC interpreter; execute with the guest loader.
    rootfs_probe_gl() { (run_rootfs_command /usr/bin/timeout 15 /lib/ld-linux-aarch64.so.1 /opt/games-runtime/diagnostics/glxinfo -B); }
    opengl_probe_renderer rootfs_probe_gl || terminal_failure virgl_context_probe_failed null true
    ;;
esac

emit RUNNING STARTING_AUDIO 60 null '' false starting_audio
GUEST_PULSE_SERVER=0
case "$AUDIO_DRIVER" in
    pulseaudio)
        unset PULSE_SERVER
        HOST_PULSEAUDIO="$TERMUX_FILES_DIR/usr/bin/pulseaudio"
        HOST_PKG="$TERMUX_FILES_DIR/usr/bin/pkg"
        if [ ! -x "$HOST_PULSEAUDIO" ]; then
            [ "$MANIFEST_SCHEMA" != 3 ] || terminal_failure rootfs_configuration_prepare_required null true
            printf '%s\n' 'PulseAudio is missing from the Termux prefix; installing the shared host audio server.' \
                >> "$LOG_PATH"
            if [ -x "$HOST_PKG" ]; then
                DEBIAN_FRONTEND=noninteractive "$HOST_PKG" install -y \
                    -o Dpkg::Options::=--force-confdef \
                    -o Dpkg::Options::=--force-confold \
                    pulseaudio >> "$LOG_PATH" 2>&1 || \
                    printf '%s\n' 'PulseAudio installation failed; continuing without audio.' >> "$LOG_PATH"
            else
                printf '%s\n' 'Termux pkg is unavailable; continuing without audio.' >> "$LOG_PATH"
            fi
        fi
        if [ ! -x "$HOST_PULSEAUDIO" ]; then
            printf '%s\n' 'PulseAudio is unavailable in the Termux prefix; continuing without audio.' \
                >> "$LOG_PATH"
        elif ! "$HOST_PULSEAUDIO" --check >/dev/null 2>&1; then
            "$HOST_PULSEAUDIO" --start --load="module-native-protocol-tcp auth-ip-acl=127.0.0.1 auth-anonymous=1" \
                --exit-idle-time=-1 >> "$LOG_PATH" 2>&1 || \
                printf '%s\n' 'PulseAudio could not start; continuing without audio.' >> "$LOG_PATH"
            if "$HOST_PULSEAUDIO" --check >/dev/null 2>&1; then AUDIO_OWNED=1; fi
        fi
        if [ -x "$HOST_PULSEAUDIO" ] && "$HOST_PULSEAUDIO" --check >/dev/null 2>&1; then
            export PULSE_SERVER=127.0.0.1
            GUEST_PULSE_SERVER=1
        else
            unset PULSE_SERVER
        fi
        ;;
    *) terminal_failure rootfs_audio_driver_missing null true ;;
esac

if [ "$MANIFEST_SCHEMA" = 3 ]; then
    resolve_external_template_identity
    require_external_prepared_prefix
else
    resolve_template_prefix_archive
    warmup_rootfs_prefix
fi

# English uses the always-present C.UTF-8 locale; Chinese uses the locale
# setuped above. This remains a game-level override.
case "${GAMES_LOCALE:-}" in
    en_US.UTF-8|en_US.utf8) GUEST_LOCALE=C.UTF-8 ;;
    zh_CN.UTF-8|zh_CN.utf8) GUEST_LOCALE=zh_CN.UTF-8 ;;
esac

# Each launch clears the previous D3D layer in this profile's prefix. Hangover's
# own PE builtins must be restored before the selected DXVK DLLs are overlaid.
clear_rootfs_dx_dlls() {
    proot_reset_d3d_dlls || terminal_failure "${PROOT_D3D_ERROR:-rootfs_dx_cleanup_failed}" null true
}
case "$DX_WRAPPER" in
    shared-wined3d-10.0|shared-wined3d-8.20|shared-wined3d-8.0.2|shared-wined3d-7.21|shared-wined3d-7.8|shared-wined3d-7.2|shared-wined3d-4.21|shared-wined3d-4.13)
        [ "$RUNTIME_TRANSLATOR" = box64 ] || terminal_failure wined3d_requires_box64
        ogl_64=$(rootfs_component_host "/opt/games-runtime/$DX_WRAPPER/system32") || terminal_failure rootfs_binding_missing
        ogl_32=$(rootfs_component_host "/opt/games-runtime/$DX_WRAPPER/syswow64") || terminal_failure rootfs_binding_missing
        opengl_require_dll_pair "$ogl_64" "$ogl_32" || terminal_failure wined3d_payload_missing
        clear_rootfs_dx_dlls
        opengl_copy_dll_pair "$ogl_64" "$ogl_32" "$PREFIX_PATH" || terminal_failure wined3d_activation_failed
        export WINEDLLOVERRIDES='d3d8,d3d9,d3d10,d3d10_1,d3d10core,d3d11,dxgi,ddraw,wined3d=n;d3d12,d3d12core=b'
        ;;
    rootfs_dxvk_*|custom-dxvk-?*|shared-dxvk-verteck-1.10.3|shared-dxvk-3.2.1|shared-dxvk-3.1.1|shared-dxvk-3.0.2|shared-dxvk-2.7.1|shared-dxvk-2.6.2|shared-dxvk-2.5.3|shared-dxvk-2.4.1|shared-dxvk-2.3.1|shared-dxvk-2.2|shared-dxvk-2.1|shared-dxvk-2.0|shared-dxvk-gplasync-3.1.1-1|shared-dxvk-gplasync-3.0-1|shared-dxvk-gplasync-2.7.1-1|shared-dxvk-gplasync-2.6.2-1|shared-dxvk-gplasync-2.5.3-1|shared-dxvk-gplasync-2.4.1-1|shared-dxvk-gplasync-2.3.1-1|shared-dxvk-gplasync-2.1-4)
        # The dxWrapper value doubles as the install dir name set up by setup-container.sh.
        case "$DX_WRAPPER" in custom-dxvk-*)
            case "$DX_WRAPPER" in *[!A-Za-z0-9._-]*) terminal_failure custom_dxvk_id_invalid ;; esac
            DXVK_SYSTEM32=$(rootfs_component_host "/opt/dxvk/$DX_WRAPPER/x64") || terminal_failure rootfs_binding_missing
            DXVK_SYSWOW64=$(rootfs_component_host "/opt/dxvk/$DX_WRAPPER/x32") || terminal_failure rootfs_binding_missing
            rootfs_require_custom_receipt "/opt/dxvk/$DX_WRAPPER" "$DX_WRAPPER" dxvk
            ;;
            *)
                DXVK_SYSTEM32=$(rootfs_component_host "/opt/games-runtime/$DX_WRAPPER/system32") || terminal_failure rootfs_binding_missing
                DXVK_SYSWOW64=$(rootfs_component_host "/opt/games-runtime/$DX_WRAPPER/syswow64") || terminal_failure rootfs_binding_missing
                ;;
        esac
        [ -d "$DXVK_SYSTEM32" ] && [ -d "$DXVK_SYSWOW64" ] || \
            terminal_failure rootfs_dxvk_payload_missing null true
        for dxvk_source_directory in "$DXVK_SYSTEM32" "$DXVK_SYSWOW64"; do
            dxvk_arch_count=0
            for source in "$dxvk_source_directory"/*.dll; do
                [ ! -f "$source" ] || dxvk_arch_count=$((dxvk_arch_count + 1))
            done
            [ "$dxvk_arch_count" -gt 0 ] || terminal_failure rootfs_dxvk_payload_missing null true
        done
        DXVK_ARCH64=$(proot_dxvk_validate_directory "$DXVK_SYSTEM32" 64 "$RUNTIME_TRANSLATOR") || \
            terminal_failure rootfs_dxvk_architecture_mismatch null true
        DXVK_ARCH32=$(proot_dxvk_validate_directory "$DXVK_SYSWOW64" 32 "$RUNTIME_TRANSLATOR") || \
            terminal_failure rootfs_dxvk_architecture_mismatch null true
        printf 'PRoot DXVK: component=%s translator=%s system32=%s syswow64=%s\n' \
            "$DX_WRAPPER" "$RUNTIME_TRANSLATOR" "$DXVK_ARCH64" "$DXVK_ARCH32" >> "$LOG_PATH"
        clear_rootfs_dx_dlls
        mkdir -p "$PREFIX_PATH/drive_c/windows/system32" "$PREFIX_PATH/drive_c/windows/syswow64"
        DXVK_FILE_COUNT=0
        for source in "$DXVK_SYSTEM32"/*.dll; do
            [ -f "$source" ] || continue
            rm -f "$PREFIX_PATH/drive_c/windows/system32/${source##*/}" || terminal_failure rootfs_dxvk_install_failed
            cp "$source" "$PREFIX_PATH/drive_c/windows/system32/" || terminal_failure rootfs_dxvk_install_failed
            DXVK_FILE_COUNT=$((DXVK_FILE_COUNT + 1))
        done
        for source in "$DXVK_SYSWOW64"/*.dll; do
            [ -f "$source" ] || continue
            rm -f "$PREFIX_PATH/drive_c/windows/syswow64/${source##*/}" || terminal_failure rootfs_dxvk_install_failed
            cp "$source" "$PREFIX_PATH/drive_c/windows/syswow64/" || terminal_failure rootfs_dxvk_install_failed
            DXVK_FILE_COUNT=$((DXVK_FILE_COUNT + 1))
        done
        [ "$DXVK_FILE_COUNT" -gt 0 ] || terminal_failure rootfs_dxvk_payload_missing null true
        export WINEDLLOVERRIDES='d3d8,d3d9,d3d10core,d3d11,dxgi=n;d3d12,d3d12core,ddraw,wined3d=b'
        ;;
    rootfs-wined3d)
        clear_rootfs_dx_dlls
        export WINEDLLOVERRIDES='d3d8,d3d9,d3d10,d3d10_1,d3d10core,d3d11,dxgi,d3d12,d3d12core,ddraw,wined3d=b'
        ;;
    *) terminal_failure rootfs_dx_wrapper_missing null true ;;
esac

apply_rootfs_game_options
if [ "$DESKTOP_ONLY" = 1 ]; then
    shared_guest_target=
    [ -z "$WINE_SHARED_SOURCE" ] || shared_guest_target=/sdcard
    wine_shared_storage_drive "$PREFIX_PATH" "$shared_guest_target" "$GAME_ROOT" >> "$LOG_PATH" 2>&1 || true
fi
[ -z "${GAMES_DLL_D3D:-}" ] || printf 'Explicit Direct3D DLL override: %s supersedes selected layer\n' "$GAMES_DLL_D3D" >> "$LOG_PATH"
[ -n "${GAMES_DLL_D3D:-}" ] && export WINEDLLOVERRIDES="${WINEDLLOVERRIDES:+$WINEDLLOVERRIDES;}d3d8,d3d9,d3d10core,d3d11,dxgi=${GAMES_DLL_D3D}"
[ -n "${GAMES_DLL_DSOUND:-}" ] && export WINEDLLOVERRIDES="${WINEDLLOVERRIDES:+$WINEDLLOVERRIDES;}dsound=${GAMES_DLL_DSOUND}"
[ -n "${GAMES_DLL_DMUSIC:-}" ] && export WINEDLLOVERRIDES="${WINEDLLOVERRIDES:+$WINEDLLOVERRIDES;}dmusic=${GAMES_DLL_DMUSIC}"
[ -n "${GAMES_DLL_DSHOW:-}" ] && export WINEDLLOVERRIDES="${WINEDLLOVERRIDES:+$WINEDLLOVERRIDES;}quartz=${GAMES_DLL_DSHOW}"
[ -n "${GAMES_DLL_DPLAY:-}" ] && export WINEDLLOVERRIDES="${WINEDLLOVERRIDES:+$WINEDLLOVERRIDES;}dplayx=${GAMES_DLL_DPLAY}"

# Controller: release the patched xinput/dinput DLLs and wine-bridge.exe into the prefix (the game is then started
# through wine-bridge.exe, the Wine end of the controller bridge) and switch the DLLs on.
# Deployment failure terminates launch; API flags must never silently be ignored.
. "$(dirname "$SCRIPT_PATH")/controller_runtime.sh"
# The arm64 Hangover Wine takes its own build of the DLLs (wine-hangover/ in the payload) as builtin DLLs from the guest
# Wine's lib/wine and from the prefix; the x86 copies would break it, and "native" would reject the builtin marker.
if [ "$RUNTIME_TRANSLATOR" = hangover ] && [ "${WINE_PACKAGE#custom-wine-}" != "$WINE_PACKAGE" ]; then
    # Custom versions are immutable. The builtin Hangover patcher writes guest /usr/lib/wine
    # and cannot safely provide the custom build's builtin DLLs. Terminate this launch.
    printf 'ERROR: controller injection is unavailable for custom Hangover.\n' >> "$LOG_PATH"
    false
elif [ "$RUNTIME_TRANSLATOR" = hangover ]; then
    install_games_controller_hangover "$PREFIX_PATH" "$(dirname "$SCRIPT_PATH")" "$ROOTFS_CANONICAL/usr/lib/wine" >> "$LOG_PATH" 2>&1
else
    install_games_controller_runtime "$PREFIX_PATH" "$(dirname "$SCRIPT_PATH")" >> "$LOG_PATH" 2>&1
fi
if [ $? -eq 0 ]; then
    CONTROLLER_WRAPPER=$GAMES_WINE_BRIDGE_WINDOWS_PATH
else
    terminal_failure controller_runtime_install_failed
fi
# Apply both input library settings. Defaults are native,builtin; Hangover also supports builtin, but not pure native.
if ! CONTROLLER_DLL_OVERRIDES=$(games_controller_dll_overrides "$RUNTIME_TRANSLATOR"); then
    terminal_failure controller_dll_load_order_unsupported
fi
[ -z "$CONTROLLER_DLL_OVERRIDES" ] || export WINEDLLOVERRIDES="${WINEDLLOVERRIDES:+$WINEDLLOVERRIDES;}$CONTROLLER_DLL_OVERRIDES"

[ ! -e "$CANCEL_PATH" ] || CANCELLED=1
if [ "$CANCELLED" = 1 ]; then
    emit CANCELLED COMPLETE 100 null cancelled false cancelled
    exit 0
fi

emit RUNNING STARTING_GAME 80 null '' false starting_game
emit RUNNING WAITING_FIRST_FRAME 90 null '' false waiting_first_frame
if games_controller_wait_ready "$SPEC_PATH" "$TASK_ID" "$CANCEL_PATH"; then :; else
    ready_status=$?
    if [ "$ready_status" = 2 ]; then
        emit CANCELLED COMPLETE 100 null cancelled false cancelled_waiting_controller
        exit 0
    fi
    terminal_failure controller_bridge_not_ready null true
fi
# X11 is needed in either mode; only the Wine desktop wrapper is optional.
if [ "$DESKTOP_ONLY" = 1 ]; then
    printf 'Wine launch mode: desktop-only (%s)\n' "$RESOLUTION" >> "$LOG_PATH"
    # Desktop-only launch: open the bare Wine virtual desktop, do NOT run the game executable.
    if [ "$RUNTIME_TRANSLATOR" = hangover ]; then
        set -- explorer "/desktop=shell,$RESOLUTION" "$CONTROLLER_WRAPPER" /desktop-service
    else
        set -- "$GUEST_WINE" explorer "/desktop=shell,$RESOLUTION" "$CONTROLLER_WRAPPER" /desktop-service
    fi
else
    # Built-in winefile is available in every Wine prefix and needs no imported EXE.
    if [ "$WINE_FILE_BROWSER" = 1 ]; then
        GUEST_EXECUTABLE='C:\windows\system32\winefile.exe'
    fi
    # The program is started by wine-bridge.exe when the controller bridge is installed, and that takes a Windows path.
    GAME_TARGET=$GUEST_EXECUTABLE
    if [ "$WINE_FILE_BROWSER" = 0 ] && [ -n "$CONTROLLER_WRAPPER" ]; then
        GAME_TARGET=$(games_controller_windows_target "$GUEST_EXECUTABLE")
    fi
    if [ "${GAMES_WINE_VIRTUAL_DESKTOP:-1}" = 1 ]; then
        printf 'Wine launch mode: virtual-desktop (%s)\n' "$RESOLUTION" >> "$LOG_PATH"
        set -- explorer "/desktop=shell,$RESOLUTION" ${CONTROLLER_WRAPPER:+"$CONTROLLER_WRAPPER"} "$GAME_TARGET" "$@"
    else
        printf 'Wine launch mode: program-only\n' >> "$LOG_PATH"
        [ -n "$CONTROLLER_WRAPPER" ] || terminal_failure program_window_bridge_missing
        set -- "$CONTROLLER_WRAPPER" /borderless "$RESOLUTION" "$GAME_TARGET" "$@"
    fi
    if [ "$RUNTIME_TRANSLATOR" != hangover ]; then set -- "$GUEST_WINE" "$@"; fi
fi
GAMES_EFFECTIVE_CPU_CORES="${GAMES_CPU_CORES:-${GAMES_CPU_CORES_32:-}}"
if [ -n "$GAMES_EFFECTIVE_CPU_CORES" ]; then
    case "$GAMES_EFFECTIVE_CPU_CORES" in *[!0-9,-]*|'') terminal_failure invalid_cpu_affinity ;; esac
    # "$@" at this point is already the correct guest-side command line built above (which already
    # includes GUEST_WINE for the box64/fex case, and omits it for hangover) -- taskset just needs
    # GUEST_COMMAND (the actual binary to exec: wine itself for hangover, box64/FEXInterpreter for
    # the standalone-translator paths) prepended in front of it. Do not special-case GUEST_WINE
    # here too: that previously substituted an *empty* string as the exec target for hangover
    # (GUEST_WINE is intentionally blank there), so taskset always failed with "No such file or
    # directory" whenever a CPU affinity was set together with the hangover translator.
    set -- -c "$GAMES_EFFECTIVE_CPU_CORES" "$GUEST_COMMAND" "$@"
    run_game_session /usr/bin/taskset "$@" >> "$LOG_PATH" 2>&1 &
else
    run_game_session "$GUEST_COMMAND" "$@" >> "$LOG_PATH" 2>&1 &
fi
PROOT_PID=$!

STARTED_AT=$(date +%s)
while kill -0 "$PROOT_PID" 2>/dev/null; do
    if [ -e "$CANCEL_PATH" ]; then
        CANCELLED=1
        stop_owned_session || terminal_failure rootfs_session_cleanup_failed
        break
    fi
    now=$(date +%s)
    if [ $((now - STARTED_AT)) -ge "$TIMEOUT_SECONDS" ]; then
        terminal_failure launch_timeout null true
    fi
    sleep 1
done

EXIT_CODE=0
if [ -n "$PROOT_PID" ]; then
    wait "$PROOT_PID"
    EXIT_CODE=$?
fi
PROOT_PID=
emit RUNNING CLEANING 95 null '' false cleaning
stop_owned_session || terminal_failure rootfs_session_cleanup_failed
if [ "$CANCELLED" = 1 ] || [ -e "$CANCEL_PATH" ]; then
    emit CANCELLED COMPLETE 100 null cancelled false cancelled
elif [ "$EXIT_CODE" -eq 0 ]; then
    emit SUCCEEDED COMPLETE 100 0 '' false exited
else
    terminal_failure wine_exit_nonzero "$EXIT_CODE" true
fi
