#!/bin/sh
# Wine prefix resources shared by PRoot preparation and the read-only launch check.
proot_prepare_error() {
    printf '%s\n' "$1" >&2
}

proot_dx_resources() (
    mode=$1
    identity="$WINE_PACKAGE:$RUNTIME_TRANSLATOR:$DX_WRAPPER"
    case "$DX_WRAPPER" in
        shared-wined3d-10.0|shared-wined3d-8.20|shared-wined3d-8.0.2|shared-wined3d-7.21|shared-wined3d-7.8|shared-wined3d-7.2|shared-wined3d-4.21|shared-wined3d-4.13)
            [ "$RUNTIME_TRANSLATOR" = box64 ] || { proot_prepare_error wined3d_requires_box64; return 1; }
            ogl_64=$(rootfs_component_host "/opt/games-runtime/$DX_WRAPPER/system32") || { proot_prepare_error rootfs_binding_missing; return 1; }
            ogl_32=$(rootfs_component_host "/opt/games-runtime/$DX_WRAPPER/syswow64") || { proot_prepare_error rootfs_binding_missing; return 1; }
            if [ "$mode" = check ]; then
                wine_resources_match "$PREFIX_PATH" rootfs-dx "$identity" "${ogl_64%/*}"
                return
            fi
            opengl_require_dll_pair "$ogl_64" "$ogl_32" || { proot_prepare_error wined3d_payload_missing; return 1; }
            proot_reset_d3d_dlls || {
                proot_prepare_error "${PROOT_D3D_ERROR:-rootfs_dx_cleanup_failed}"
                return 1
            }
            opengl_copy_dll_pair "$ogl_64" "$ogl_32" "$PREFIX_PATH" || { proot_prepare_error wined3d_activation_failed; return 1; }
            wine_resources_publish "$PREFIX_PATH" rootfs-dx "$identity" "${ogl_64%/*}"
            ;;
        rootfs_dxvk_*|custom-dxvk-?*|shared-dxvk-verteck-1.10.3|shared-dxvk-3.2.1|shared-dxvk-3.1.1|shared-dxvk-3.0.2|shared-dxvk-2.7.1|shared-dxvk-2.6.2|shared-dxvk-2.5.3|shared-dxvk-2.4.1|shared-dxvk-2.3.1|shared-dxvk-2.2|shared-dxvk-2.1|shared-dxvk-2.0|shared-dxvk-gplasync-3.1.1-1|shared-dxvk-gplasync-3.0-1|shared-dxvk-gplasync-2.7.1-1|shared-dxvk-gplasync-2.6.2-1|shared-dxvk-gplasync-2.5.3-1|shared-dxvk-gplasync-2.4.1-1|shared-dxvk-gplasync-2.3.1-1|shared-dxvk-gplasync-2.1-4)
            # The dxWrapper value doubles as the install dir name set up by setup-container.sh.
            case "$DX_WRAPPER" in custom-dxvk-*)
                case "$DX_WRAPPER" in *[!A-Za-z0-9._-]*) proot_prepare_error custom_dxvk_id_invalid; return 1 ;; esac
                DXVK_SYSTEM32=$(rootfs_component_host "/opt/dxvk/$DX_WRAPPER/x64") || { proot_prepare_error rootfs_binding_missing; return 1; }
                DXVK_SYSWOW64=$(rootfs_component_host "/opt/dxvk/$DX_WRAPPER/x32") || { proot_prepare_error rootfs_binding_missing; return 1; }
                rootfs_require_custom_receipt "/opt/dxvk/$DX_WRAPPER" "$DX_WRAPPER" dxvk
                ;;
                *)
                    DXVK_SYSTEM32=$(rootfs_component_host "/opt/games-runtime/$DX_WRAPPER/system32") || { proot_prepare_error rootfs_binding_missing; return 1; }
                    DXVK_SYSWOW64=$(rootfs_component_host "/opt/games-runtime/$DX_WRAPPER/syswow64") || { proot_prepare_error rootfs_binding_missing; return 1; }
                    ;;
            esac
            if [ "$mode" = check ]; then
                wine_resources_match "$PREFIX_PATH" rootfs-dx "$identity" "${DXVK_SYSTEM32%/*}"
                return
            fi
            [ -d "$DXVK_SYSTEM32" ] && [ -d "$DXVK_SYSWOW64" ] || \
                { proot_prepare_error rootfs_dxvk_payload_missing; return 1; }
            for dxvk_source_directory in "$DXVK_SYSTEM32" "$DXVK_SYSWOW64"; do
                dxvk_arch_count=0
                for source in "$dxvk_source_directory"/*.dll; do
                    [ ! -f "$source" ] || dxvk_arch_count=$((dxvk_arch_count + 1))
                done
                [ "$dxvk_arch_count" -gt 0 ] || { proot_prepare_error rootfs_dxvk_payload_missing; return 1; }
            done
            DXVK_ARCH64=$(proot_dxvk_validate_directory "$DXVK_SYSTEM32" 64 "$RUNTIME_TRANSLATOR") || \
                { proot_prepare_error rootfs_dxvk_architecture_mismatch; return 1; }
            DXVK_ARCH32=$(proot_dxvk_validate_directory "$DXVK_SYSWOW64" 32 "$RUNTIME_TRANSLATOR") || \
                { proot_prepare_error rootfs_dxvk_architecture_mismatch; return 1; }
            printf 'PRoot DXVK: component=%s translator=%s system32=%s syswow64=%s\n' \
                "$DX_WRAPPER" "$RUNTIME_TRANSLATOR" "$DXVK_ARCH64" "$DXVK_ARCH32" >> "$LOG_PATH"
            proot_reset_d3d_dlls || {
                proot_prepare_error "${PROOT_D3D_ERROR:-rootfs_dx_cleanup_failed}"
                return 1
            }
            mkdir -p "$PREFIX_PATH/drive_c/windows/system32" "$PREFIX_PATH/drive_c/windows/syswow64" || return 1
            DXVK_FILE_COUNT=0
            for source in "$DXVK_SYSTEM32"/*.dll; do
                [ -f "$source" ] || continue
                rm -f "$PREFIX_PATH/drive_c/windows/system32/${source##*/}" || { proot_prepare_error rootfs_dxvk_install_failed; return 1; }
                cp "$source" "$PREFIX_PATH/drive_c/windows/system32/" || { proot_prepare_error rootfs_dxvk_install_failed; return 1; }
                DXVK_FILE_COUNT=$((DXVK_FILE_COUNT + 1))
            done
            for source in "$DXVK_SYSWOW64"/*.dll; do
                [ -f "$source" ] || continue
                rm -f "$PREFIX_PATH/drive_c/windows/syswow64/${source##*/}" || { proot_prepare_error rootfs_dxvk_install_failed; return 1; }
                cp "$source" "$PREFIX_PATH/drive_c/windows/syswow64/" || { proot_prepare_error rootfs_dxvk_install_failed; return 1; }
                DXVK_FILE_COUNT=$((DXVK_FILE_COUNT + 1))
            done
            [ "$DXVK_FILE_COUNT" -gt 0 ] || { proot_prepare_error rootfs_dxvk_payload_missing; return 1; }
            wine_resources_publish "$PREFIX_PATH" rootfs-dx "$identity" "${DXVK_SYSTEM32%/*}"
            ;;
        rootfs-wined3d)
            if [ "$mode" = check ]; then
                wine_resources_match "$PREFIX_PATH" rootfs-dx "$identity"
                return
            fi
            proot_reset_d3d_dlls || {
                proot_prepare_error "${PROOT_D3D_ERROR:-rootfs_dx_cleanup_failed}"
                return 1
            }
            wine_resources_publish "$PREFIX_PATH" rootfs-dx "$identity"
            ;;
        *) proot_prepare_error rootfs_dx_wrapper_missing; return 1 ;;
    esac
)

proot_dx_overrides() {
    case "$DX_WRAPPER" in
        rootfs-wined3d)
            WINEDLLOVERRIDES='d3d8,d3d9,d3d10,d3d10_1,d3d10core,d3d11,dxgi,d3d12,d3d12core,ddraw,wined3d=b' ;;
        shared-wined3d-*)
            WINEDLLOVERRIDES='d3d8,d3d9,d3d10,d3d10_1,d3d10core,d3d11,dxgi,ddraw,wined3d=n;d3d12,d3d12core=b' ;;
        *)
            WINEDLLOVERRIDES='d3d8,d3d9,d3d10core,d3d11,dxgi=n;d3d12,d3d12core,ddraw,wined3d=b' ;;
    esac
    export WINEDLLOVERRIDES
}

proot_controller_resources() {
    case "$RUNTIME_TRANSLATOR:$WINE_PACKAGE" in
        hangover:custom-wine-*)
            proot_prepare_error controller_custom_hangover_unsupported
            return 1 ;;
        hangover:*)
            case "$1" in
                prepare) install_games_controller_hangover "$PREFIX_PATH" "$WINE_PREPARATION_DIR" "$ROOTFS_CANONICAL/usr/lib/wine" ;;
                check) games_controller_ready "$PREFIX_PATH" "$WINE_PREPARATION_DIR" "$ROOTFS_CANONICAL/usr" 1 ;;
                *) return 1 ;;
            esac ;;
        *)
            case "$1" in
                prepare) install_games_controller_runtime "$PREFIX_PATH" "$WINE_PREPARATION_DIR" ;;
                check) games_controller_ready "$PREFIX_PATH" "$WINE_PREPARATION_DIR" ;;
                *) return 1 ;;
            esac ;;
    esac
}
