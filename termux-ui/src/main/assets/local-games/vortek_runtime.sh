#!/bin/sh
# GLIBC client only; the Android X server retains its system Vulkan loader.
vortek_is_component() { [ "$1" = shared-vortek-client-r4 ]; }

vortek_check_payload() (
    vr_root=$1
    [ -d "$vr_root" ] && [ ! -L "$vr_root" ] && [ -f "$vr_root/SHA256SUMS" ] &&
        [ ! -L "$vr_root/SHA256SUMS" ] && [ "$(wc -c < "$vr_root/SHA256SUMS")" -le 4096 ] || exit 1
    vr_seen=' '
    vr_count=0
    while IFS= read -r vr_line; do
        printf '%s\n' "$vr_line" | LC_ALL=C grep -Eq '^[0-9a-f]{64}  (lib/libvulkan_vortek.so|bin/vortek-probe|build.properties|LICENSE)$' || exit 1
        vr_path=${vr_line#*  }
        case "$vr_seen" in *" $vr_path "*) exit 1 ;; esac
        vr_seen="$vr_seen$vr_path "
        vr_count=$((vr_count + 1))
        [ -s "$vr_root/$vr_path" ] && [ ! -L "$vr_root/$vr_path" ] || exit 1
    done < "$vr_root/SHA256SUMS"
    [ "$vr_count" = 4 ] || exit 1
    for vr_path in lib/libvulkan_vortek.so bin/vortek-probe; do
        [ "$(od -An -tx1 -N6 "$vr_root/$vr_path" | tr -d ' \n')" = 7f454c460201 ] &&
            [ "$(od -An -tx1 -j18 -N2 "$vr_root/$vr_path" | tr -d ' \n')" = b700 ] || exit 1
    done
    [ ! -L "$vr_root/lib" ] && [ ! -L "$vr_root/bin" ] || exit 1
    [ ! -L "$vr_root/.wine-component.properties" ] || exit 1
    vr_unlisted=$(find "$vr_root" -mindepth 1 ! \( \
        -path "$vr_root/lib" -o -path "$vr_root/bin" -o \
        -path "$vr_root/lib/libvulkan_vortek.so" -o -path "$vr_root/bin/vortek-probe" -o \
        -path "$vr_root/build.properties" -o -path "$vr_root/LICENSE" -o \
        -path "$vr_root/SHA256SUMS" -o -path "$vr_root/.wine-component.properties" \) -print) || exit 1
    [ -z "$vr_unlisted" ] || exit 1
    grep -Fqx 'commit=b1730c5def9b575672e671aee11d79ae7adc63d1' "$vr_root/build.properties" &&
        grep -Fqx 'protocol=termux-v1' "$vr_root/build.properties" &&
        grep -Fqx 'clientRevision=4' "$vr_root/build.properties" &&
        grep -Fqx 'loaderInterface=5' "$vr_root/build.properties" &&
        grep -Fqx 'architecture=aarch64' "$vr_root/build.properties" &&
        grep -Fqx 'libc=glibc' "$vr_root/build.properties" || exit 1
    cd "$vr_root" && sha256sum -c --quiet SHA256SUMS
)

vortek_require_combination() {
    case "$1" in wined3d|rootfs-wined3d|shared-wined3d-*)
        printf 'ERROR: runtime_combination_unsupported:vortek_opengl\n' >&2; return 1 ;;
    esac
    # Prefix preparation can run before x_server_common is sourced.
    vr_xserver=${X_SERVER_BACKEND:-}
    if command -v x_server_backend >/dev/null 2>&1; then
        vr_xserver=$(x_server_backend) || return 1
    elif [ -z "$vr_xserver" ]; then
        vr_marker="${GAMES_RUNTIME_SCRIPT_DIR:-${SCRIPT_DIR:-.}}/x-server-backend"
        if [ -e "$vr_marker" ]; then
            [ -f "$vr_marker" ] && [ "$(wc -c < "$vr_marker")" -le 64 ] || return 1
            vr_xserver=$(cat "$vr_marker") || return 1
        else vr_xserver=legacy; fi
    fi
    vr_xserver=${vr_xserver#"${vr_xserver%%[![:space:]]*}"}
    vr_xserver=${vr_xserver%"${vr_xserver##*[![:space:]]}"}
    case "$vr_xserver" in
        legacy) ;;
        libxserver)
            vr_prefix=${X_SERVER_PREFIX:-${PREFIX:-${TERMUX_FILES_DIR:-/data/data/com.termux/files}/usr}}
            [ -x "$vr_prefix/bin/Xlorie" ] && [ -s "$vr_prefix/lib/libtermux-render.so" ] &&
                [ "$(cat "$vr_prefix/share/libxserver/protocol-version" 2>/dev/null)" = 3 ] &&
                [ "$(cat "$vr_prefix/share/termux-render/protocol-version" 2>/dev/null)" = 3 ] || {
                graphics_record_failure libxserver_components_missing
                printf 'ERROR: libxserver_components_missing\n' >&2; return 1;
            } ;;
        *) graphics_record_failure vortek_xserver_unsupported; printf 'ERROR: vortek_xserver_unsupported\n' >&2; return 1 ;; esac
}

vortek_write_icd() {
    vr_prefix=$1; vr_library=$2
    case "$vr_prefix:$vr_library" in *[!A-Za-z0-9/._:-]*) return 1 ;; esac
    [ ! -L "$vr_prefix/termux-boxmeta" ] || return 1
    mkdir -p "$vr_prefix/termux-boxmeta" || return 1
    vr_icd="$vr_prefix/termux-boxmeta/vortek-icd.json"
    [ ! -L "$vr_icd" ] && [ ! -L "$vr_icd.tmp" ] || return 1
    printf '{"file_format_version":"1.0.0","ICD":{"library_path":"%s/lib/libvulkan_vortek.so","api_version":"1.3.128"}}\n' \
        "$vr_library" > "$vr_icd.tmp" && mv "$vr_icd.tmp" "$vr_icd"
}

vortek_native_configure() {
    vortek_require_combination "$TERMUX_BOX_DXWRAPPER" || return 1
    VORTEK_RUNTIME_HOST_ROOT="$TERMUX_GLIBC_DIR/components/$TERMUX_BOX_GRAPHICS_DRIVER"
    vortek_check_payload "$VORTEK_RUNTIME_HOST_ROOT" || { graphics_record_failure vortek_payload_invalid; printf 'ERROR: vortek_payload_invalid\n' >&2; return 1; }
    vortek_write_icd "$WINEPREFIX" "$VORTEK_RUNTIME_HOST_ROOT" || return 1
    NATIVE_GL_LIBRARY_PATH="$VORTEK_RUNTIME_HOST_ROOT/lib:$TERMUX_GLIBC_DIR/lib"
    for vr_binary in "$VORTEK_RUNTIME_HOST_ROOT/lib/libvulkan_vortek.so" "$VORTEK_RUNTIME_HOST_ROOT/bin/vortek-probe"; do
        "$NATIVE_GLIBC_LOADER" --library-path "$NATIVE_GL_LIBRARY_PATH" --list "$vr_binary" || {
            graphics_record_failure vortek_dependencies_missing; printf 'ERROR: vortek_dependencies_missing\n' >&2; return 1;
        }
    done
    export VK_DRIVER_FILES="$WINEPREFIX/termux-boxmeta/vortek-icd.json" VK_ICD_FILENAMES="$WINEPREFIX/termux-boxmeta/vortek-icd.json"
    VORTEK_RUNTIME_CLIENT_SOCKET=$TERMUX_VULKAN_BROKER_SOCKET
    VORTEK_RUNTIME_ENABLED=1
    export NATIVE_GL_LIBRARY_PATH
    printf 'Vortek selected: component=%s translator=%s ICD=%s socket=%s driver=Android-system-Vulkan\n' \
        "$TERMUX_BOX_GRAPHICS_DRIVER" "${TERMUX_BOX_TRANSLATOR:-box64}" "$VK_DRIVER_FILES" "$TERMUX_VULKAN_BROKER_SOCKET"
}

vortek_proot_configure() {
    vortek_require_combination "$DX_WRAPPER" || return 1
    case "$PROOT_BINDING_ROLES" in *' VORTEK '*) ;; *) return 1 ;; esac
    VORTEK_RUNTIME_GUEST_ROOT="/opt/games-runtime/$GRAPHICS_DRIVER"
    VORTEK_RUNTIME_HOST_ROOT=$(proot_binding_host_path "$VORTEK_RUNTIME_GUEST_ROOT") || return 1
    vortek_check_payload "$VORTEK_RUNTIME_HOST_ROOT" || { graphics_record_failure vortek_payload_invalid; printf 'ERROR: vortek_payload_invalid\n' >&2; return 1; }
    vortek_write_icd "$PREFIX_PATH" "$VORTEK_RUNTIME_GUEST_ROOT" || return 1
    export VK_DRIVER_FILES="$GUEST_PREFIX/termux-boxmeta/vortek-icd.json" VK_ICD_FILENAMES="$GUEST_PREFIX/termux-boxmeta/vortek-icd.json"
    GUEST_GL_LIBRARY_PATH="$VORTEK_RUNTIME_GUEST_ROOT/lib:/usr/lib/aarch64-linux-gnu"
    case "$RUNTIME_TRANSLATOR" in box64|hangover) ;; *) return 1 ;; esac
    VORTEK_RUNTIME_CLIENT_SOCKET=/tmp/.vortek/V0
    VORTEK_RUNTIME_ENABLED=1
    printf 'Vortek selected: component=%s translator=%s ICD=%s host_socket=%s guest_socket=%s driver=Android-system-Vulkan\n' \
        "$GRAPHICS_DRIVER" "$RUNTIME_TRANSLATOR" "$VK_DRIVER_FILES" "$TERMUX_VULKAN_BROKER_SOCKET" "$VORTEK_RUNTIME_CLIENT_SOCKET"
    proot_configure_zink
}

# Called only in Wine/probe children. Host helpers keep the real host socket path.
vortek_client_environment() {
    [ "${VORTEK_RUNTIME_ENABLED:-0}" = 1 ] || return 0
    export TERMUX_VULKAN_BROKER_SOCKET="$VORTEK_RUNTIME_CLIENT_SOCKET"
}

# Modern catalog DXVK releases require robustness2; custom DLLs declare their
# own requirements in their Vulkan log. This check never changes the selection.
vortek_probe_option() {
    case "$1" in
        shared-dxvk-2.*|shared-dxvk-3.*|shared-dxvk-gplasync-2.*|shared-dxvk-gplasync-3.*|native-dxvk-async-2.*|native-dxvk-gplasync-2.*|rootfs_dxvk_2.*|rootfs_dxvk_3.*)
            printf '%s\n' --zink-dxvk2 ;;
        *) printf '%s\n' --zink ;;
    esac
}

vortek_probe_renderer() (
    vr_log=$1; shift
    vr_attempt=0
    while [ ! -S "$TERMUX_VULKAN_BROKER_SOCKET" ] && [ "$vr_attempt" -lt 50 ]; do
        sleep 0.1; vr_attempt=$((vr_attempt + 1))
    done
    [ -S "$TERMUX_VULKAN_BROKER_SOCKET" ] || { graphics_record_failure vortek_broker_socket_missing; printf 'ERROR: vortek_broker_socket_missing\n' >&2; exit 1; }
    vr_output=$(mktemp "$TERMUX_FILES_DIR/usr/tmp/.games-vortek-probe.XXXXXXXX") || exit 1
    trap 'rm -f "$vr_output"' EXIT
    trap 'exit 129' HUP
    trap 'exit 130' INT
    trap 'exit 143' TERM
    if ! "$@" > "$vr_output" 2>&1; then
        cat "$vr_output" >> "$vr_log"
        graphics_record_failure vortek_device_probe_failed; printf 'ERROR: vortek_device_probe_failed; see %s\n' "$vr_log" >&2; exit 1
    fi
    cat "$vr_output" >> "$vr_log"
    grep -Fqx 'VORTEK_XCB_PRESENT_OK frames=1' "$vr_output" &&
        grep -Fqx VORTEK_PROBE_OK "$vr_output" && grep -Fqx VORTEK_DEVICE_MEMORY_SUBMIT_OK "$vr_output" &&
        grep -Fq 'Vortek: protocol=termux-v1 client=b1730c5-r4' "$vr_output" &&
        grep -Fq 'Vortek device: Vortek (' "$vr_output" || {
        graphics_record_failure vortek_hardware_renderer_mismatch; printf 'ERROR: vortek_hardware_renderer_mismatch\n' >&2; exit 1;
    }
)
