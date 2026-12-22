#!/bin/sh
# Selected ARM64 GLIBC ICD; shared by native ARM64 Hangover and Box64's native Vulkan wrapper.
proot_is_turnip() {
    case "$1" in ''|*[!A-Za-z0-9._-]*) return 1 ;; esac
    case "$1" in
        native-turnip-v2|native-turnip-v3.5|native-turnip-v4|native-turnip-v5|native-turnip-v6.5|native-turnip-mesa-27.0.0-20261129-r1|custom-turnip-?*) return 0 ;;
        *) return 1 ;;
    esac
}

# Run in a child: never replace the owning task process.
proot_probe_turnip_dependencies() {
    ppt_guest=$2
    case "$ppt_guest" in /opt/games-runtime/*/lib) ;; *) return 1 ;; esac
    proot_exec_bound --kill-on-exit --link2symlink --sysvipc -0 \
        -r "$1" -b /dev -b /proc -b /sys -w /root \
        /usr/bin/env -i HOME=/root PATH=/usr/bin:/bin \
        /lib/ld-linux-aarch64.so.1 --library-path "$ppt_guest:/usr/lib/aarch64-linux-gnu" \
        --list "$ppt_guest/libvulkan_freedreno.so"
}

proot_configure_turnip() {
    zink_clear_environment
    proot_is_turnip "$GRAPHICS_DRIVER" || return 1
    pt_guest="/opt/games-runtime/$GRAPHICS_DRIVER/lib"
    pt_host=$(proot_binding_host_path "$pt_guest") || return 1
    [ -s "$pt_host/libvulkan_freedreno.so" ] || return 1
    # All import/install paths validate ELF. Recheck the launch input after binding validation.
    [ "$(od -An -tx1 -N6 "$pt_host/libvulkan_freedreno.so" | tr -d ' \n')" = 7f454c460201 ] &&
        [ "$(od -An -tx1 -j18 -N2 "$pt_host/libvulkan_freedreno.so" | tr -d ' \n')" = b700 ] || return 1
    pt_api_file="$pt_host/vulkan-api-version"
    [ -f "$pt_api_file" ] && [ ! -L "$pt_api_file" ] && [ "$(wc -c < "$pt_api_file")" -le 16 ] || return 1
    pt_api=$(cat "$pt_api_file") || return 1
    printf '%s\n' "$pt_api" | LC_ALL=C grep -Eq '^1\.[0-4]\.[0-9]{1,5}$' || return 1
    # Bind identity must name exactly this driver; unrelated frozen libraries cannot satisfy it.
    case "$PROOT_BINDING_ROLES" in *' TURNIP '*) ;; *) return 1 ;; esac
    pt_bound=$(proot_binding_host_path "$pt_guest/libvulkan_freedreno.so") || return 1
    [ "$pt_bound" = "$pt_host/libvulkan_freedreno.so" ] || return 1
    [ ! -L "$PREFIX_PATH/termux-boxmeta" ] || return 1
    mkdir -p "$PREFIX_PATH/termux-boxmeta" || return 1
    pt_icd="$PREFIX_PATH/termux-boxmeta/turnip-icd.json"
    [ ! -L "$pt_icd" ] && [ ! -L "$pt_icd.tmp" ] || return 1
    printf '{"file_format_version":"1.0.0","ICD":{"library_path":"%s/libvulkan_freedreno.so","api_version":"%s"}}\n' \
        "$pt_guest" "$pt_api" > "$pt_icd.tmp" && mv "$pt_icd.tmp" "$pt_icd" || return 1
    export VK_DRIVER_FILES="$GUEST_PREFIX/termux-boxmeta/turnip-icd.json"
    export VK_ICD_FILENAMES="$VK_DRIVER_FILES"
    unset LIBGL_ALWAYS_SOFTWARE VTEST_SOCKET_NAME BOX64_LIBGL MESA_VK_WSI_PRESENT_MODE
    GUEST_GL_LIBRARY_PATH="$pt_guest:/usr/lib/aarch64-linux-gnu"
    # Hangover calls libvulkan.so.1 as a native ARM64 library. Only ordinary Wine uses Box64.
    # Box64 wraps libvulkan.so.1 automatically; there is no BOX64_VULKAN override.
    unset BOX64_VULKAN
    case "$RUNTIME_TRANSLATOR" in hangover|box64) ;; *) return 1 ;; esac
    printf 'PRoot Vulkan: component=%s translator=%s driver=%s/libvulkan_freedreno.so api=%s\n' \
        "$GRAPHICS_DRIVER" "$RUNTIME_TRANSLATOR" "$pt_guest" "$pt_api"
    case "${GAMES_ZINK_COMPONENT_ID:-}" in
        disabled)
            case "$PROOT_BINDING_ROLES" in *' ZINK '*) printf 'ERROR: zink_binding_unexpected\n' >&2; return 1 ;; esac
            return 0 ;;
        '') printf 'ERROR: zink_selection_required\n' >&2; return 1 ;;
    esac
    zink_is_component "$GAMES_ZINK_COMPONENT_ID" || { printf 'ERROR: zink_selection_invalid:%s\n' "$GAMES_ZINK_COMPONENT_ID" >&2; return 1; }
    case "$PROOT_BINDING_ROLES" in *' ZINK '*) ;; *) printf 'ERROR: zink_binding_missing\n' >&2; return 1 ;; esac
    pt_zink_guest="/opt/games-runtime/$GAMES_ZINK_COMPONENT_ID"
    pt_zink_host=$(proot_binding_host_path "$pt_zink_guest") || return 1
    zink_check_payload "$pt_zink_host" || { printf 'ERROR: zink_payload_invalid:%s\n' "$GAMES_ZINK_COMPONENT_ID" >&2; return 1; }
    GUEST_GL_LIBRARY_PATH="$pt_zink_guest/lib:$GUEST_GL_LIBRARY_PATH"
    zink_activate "$GAMES_ZINK_COMPONENT_ID" "$pt_zink_guest" "$RUNTIME_TRANSLATOR" || return 1
}
